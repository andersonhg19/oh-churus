package com.ohchurus.budget.service.impl;

import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.entity.Category;
import com.ohchurus.budget.entity.Movement;
import com.ohchurus.budget.entity.ProvisionMonth;
import com.ohchurus.budget.entity.ScheduledMovement;
import com.ohchurus.budget.enums.CategoryType;
import com.ohchurus.budget.enums.ScheduledKind;
import com.ohchurus.budget.repository.CategoryRepository;
import com.ohchurus.budget.repository.MovementRepository;
import com.ohchurus.budget.repository.ProvisionMonthRepository;
import com.ohchurus.budget.repository.ScheduledMovementRepository;
import com.ohchurus.budget.util.CalendarioDeRecurrencias;
import com.ohchurus.budget.util.CalendarioDeRecurrencias.Ocurrencia;
import com.ohchurus.budget.util.Computables;
import com.ohchurus.budget.util.PeriodUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * EL PLAN: que pasa con la plata entre un pago y el siguiente.
 *
 * Todo lo de aqui se CALCULA desde los programados y los movimientos; no hay
 * tabla de plan. Es la misma decision que el saldo de las cuentas y el arrastre
 * de los sobres: un plan guardado es un dato derivado que se desincroniza en
 * cuanto alguien cambia el parqueadero de 210.000 a 150.000, y entonces no hay
 * forma de saber cual de los dos miente. Cambiar un monto, una fecha o una
 * frecuencia reorganiza el plan solo, porque el plan no existe hasta que se
 * pregunta.
 *
 * LAS CUATRO CLASES DE SALIDA (ver ScheduledKind y la V10) son lo que permite
 * no contar nada dos veces:
 *
 *   DEDUCTION resta del ingreso (el computador que se cobra de la nomina):
 *             nunca aparece ademas como "por pagar".
 *   PAYMENT   es una obligacion con fecha.
 *   SAVING    sale, pero no es consumo: se ensena aparte.
 *   PROVISION es plata SEPARADA. No genera pendiente; lo que se compre de
 *             verdad en esa categoria se descuenta de lo separado, y lo
 *             separado no se vuelve a contar como gasto.
 *
 * PRIVACIDAD. Los programados que se leen son los de findHouseholdActive: los
 * mios y los de categorias del hogar. Lo que el otro tenga en su categoria
 * privada no entra en ninguna cuenta de las que ve el resto.
 */
@Slf4j
@Service
public class PlanFinancieroService {

    /** Cuantos dias antes de un vencimiento se avisa. */
    static final int DIAS_DE_AVISO = 3;

    private final ScheduledMovementRepository programados;
    private final MovementRepository movimientos;
    private final CategoryRepository categorias;
    private final HouseholdServiceImpl hogares;
    private final ProvisionMonthRepository bolsasDelMes;

    public PlanFinancieroService(ScheduledMovementRepository programados,
                                 MovementRepository movimientos,
                                 CategoryRepository categorias,
                                 HouseholdServiceImpl hogares,
                                 ProvisionMonthRepository bolsasDelMes) {
        this.programados = programados;
        this.movimientos = movimientos;
        this.categorias = categorias;
        this.hogares = hogares;
        this.bolsasDelMes = bolsasDelMes;
    }

    // ========================================================================
    // Las piezas: un programado visible y cada una de sus ocurrencias

    /** Un programado con lo que hace falta saber de el, resuelto una vez. */
    record Linea(ScheduledMovement p, Category cat, Long pagador, ScheduledKind clase,
                 Map<LocalDate, Movement> porClave, Map<LocalDate, BigDecimal> ajustes,
                 Set<LocalDate> omitidas) {
        boolean ingreso() { return cat != null && cat.getType() == CategoryType.INCOME; }
        boolean compartida() { return cat != null && cat.getHouseholdId() != null; }
    }

    /** Una fecha concreta de un programado, con su estado. */
    /**
     * Una fecha concreta de un programado, con su estado. monto es lo que
     * queda por pagar (o lo pagado); liberado es lo que se solto de esa fecha
     * para usarlo en otra cosa (V12). Lo planeado es la suma de los dos.
     */
    record Fecha(Linea l, LocalDate fecha, LocalDate clave, BigDecimal monto, String estado, Long movimientoId,
                 BigDecimal liberado) {
        Fecha(Linea l, LocalDate fecha, LocalDate clave, BigDecimal monto, String estado, Long movimientoId) {
            this(l, fecha, clave, monto, estado, movimientoId, BigDecimal.ZERO);
        }
        BigDecimal planeado() { return monto.add(liberado); }
        /** El valor de siempre (el del programado). */
        BigDecimal base() { return l.p().getAmount() != null ? l.p().getAmount() : BigDecimal.ZERO; }
        /** Ola 7.13: esta bolsa tiene un valor propio en este mes. */
        boolean ajustada() { return l.clase() == ScheduledKind.PROVISION && l.ajustes().containsKey(clave); }
    }

    List<Linea> visibles(Long yo) {
        List<Long> hIds = hogares.getHouseholdIds(yo);
        List<ScheduledMovement> lista = !hIds.isEmpty()
                ? programados.findHouseholdActive(yo, hIds)
                : programados.findByUserIdAndActiveTrue(yo);
        Map<Long, Category> cache = new HashMap<>();
        List<Linea> lineas = new ArrayList<>();
        /* Ola 7.13: los ajustes del mes de las bolsas, de una sola consulta. */
        Map<Long, Map<LocalDate, BigDecimal>> ajustes = new HashMap<>();
        List<Long> deBolsa = lista.stream().filter(p -> ScheduledKind.de(p.getKind()) == ScheduledKind.PROVISION)
                .map(ScheduledMovement::getId).toList();
        if (!deBolsa.isEmpty()) {
            for (ProvisionMonth a : bolsasDelMes.findByScheduledMovementIdIn(deBolsa)) {
                ajustes.computeIfAbsent(a.getScheduledMovementId(), k -> new HashMap<>()).put(a.getPeriodKey(), a.getAmount());
            }
        }
        /* Todo en lote: antes eran dos consultas por programado (sus
           movimientos y su categoria) en cada calculo del estado. */
        Set<Long> idsDeCategoria = new HashSet<>();
        lista.forEach(p -> { if (p.getCategoryId() != null) idsDeCategoria.add(p.getCategoryId()); });
        for (Category c : categorias.findAllById(idsDeCategoria)) {
            if (Boolean.TRUE.equals(c.getActive())) cache.put(c.getId(), c);
        }
        Map<Long, List<Movement>> deCadaProgramado = new HashMap<>();
        if (!lista.isEmpty()) {
            for (Movement m : movimientos.findByScheduledMovementIdIn(
                    lista.stream().map(ScheduledMovement::getId).toList())) {
                deCadaProgramado.computeIfAbsent(m.getScheduledMovementId(), k -> new ArrayList<>()).add(m);
            }
        }
        for (ScheduledMovement p : lista) {
            Category c = cache.get(p.getCategoryId());
            if (c == null) continue;
            Map<LocalDate, Movement> porClave = new HashMap<>();
            Set<LocalDate> omitidas = new HashSet<>();
            for (Movement m : deCadaProgramado.getOrDefault(p.getId(), List.of())) {
                /* Un pendiente liberado del todo queda inactivo, pero esa fecha
                   sigue existiendo en el plan: se ensena como LIBERADO. */
                boolean liberado = m.getReleasedAmount() != null && m.getReleasedAmount().signum() > 0;
                LocalDate clave = m.getPeriodStart() != null ? m.getPeriodStart() : m.getDate();
                if (!Boolean.TRUE.equals(m.getActive()) && !liberado) {
                    /* Borrado: borrar es "omitir esta vez" (guia 02 §5.3). Esa
                       fecha no se regenera, asi que tampoco se puede seguir
                       pidiendo: antes quedaba "por pagar" para siempre. */
                    if (clave != null) omitidas.add(clave);
                    continue;
                }
                porClave.putIfAbsent(clave, m);
            }
            omitidas.removeAll(porClave.keySet());
            lineas.add(new Linea(p, c, ScheduledMovementServiceImpl.pagadorDe(p),
                    ScheduledKind.de(p.getKind()), porClave, ajustes.getOrDefault(p.getId(), Map.of()), omitidas));
        }
        return lineas;
    }

    /**
     * Las fechas de una linea entre dos dias, con su estado:
     * PAGADO (confirmado), PENDIENTE, VENCIDO (paso la fecha sin confirmar),
     * PREVISTO (aun no generado) y PROVISION (plata que se separa).
     * El monto es el real si ya existe el movimiento: si el parqueadero de
     * este mes costo 150.000, el plan dice 150.000 y no 210.000.
     */
    List<Fecha> fechas(Linea l, LocalDate desde, LocalDate hasta, LocalDate hoy) {
        List<Fecha> out = new ArrayList<>();
        /* Se enumera unos dias de mas y se filtra por la fecha real: con
           "dia habil anterior", el 28 que cae sabado se paga el viernes 27, pero
           su fecha canonica (28) quedaba fuera de la ventana que termina el 27
           y el pago desaparecia de los dos periodos. */
        for (Ocurrencia o : CalendarioDeRecurrencias.ocurrenciasHasta(l.p(), hasta.plusDays(3))) {
            if (o.fecha().isBefore(desde) || o.fecha().isAfter(hasta)) continue;
            Movement m = l.porClave().get(o.clave());
            if (m == null) m = l.porClave().get(o.fecha());
            /* Omitida (se borro su pendiente): este mes no existe en el plan.
               Una bolsa no tiene pendientes: lo suyo es el "no aplica" (7.13). */
            if (m == null && l.clase() != ScheduledKind.PROVISION
                    && (l.omitidas().contains(o.clave()) || l.omitidas().contains(o.fecha()))) continue;
            BigDecimal monto = m != null && m.getAmount() != null ? m.getAmount()
                    : (l.p().getAmount() != null ? l.p().getAmount() : BigDecimal.ZERO);
            BigDecimal liberado = m != null && m.getReleasedAmount() != null ? m.getReleasedAmount() : BigDecimal.ZERO;
            boolean cerradoSinPagar = m != null && !Boolean.TRUE.equals(m.getActive());
            /* Si el pendiente ya existe, manda SU fecha: la factura que se movio
               del 1 al 15 no esta vencida el 9. */
            LocalDate cuando = m != null && m.getDate() != null ? m.getDate() : o.fecha();
            if (cerradoSinPagar) monto = BigDecimal.ZERO;
            /* Ola 7.13: la bolsa con un valor propio este mes (0 = no aplica). */
            if (l.clase() == ScheduledKind.PROVISION && l.ajustes().containsKey(o.clave())) monto = l.ajustes().get(o.clave());
            String estado;
            if (l.clase() == ScheduledKind.PROVISION) estado = "PROVISION";
            else if (cerradoSinPagar) estado = "LIBERADO";
            else if (m != null && Boolean.TRUE.equals(m.getConfirmed())) estado = "PAGADO";
            else if (cuando.isBefore(hoy)) estado = "VENCIDO";
            else if (m != null) estado = "PENDIENTE";
            else estado = "PREVISTO";
            out.add(new Fecha(l, cuando, o.clave(), monto, estado, m != null ? m.getId() : null, liberado));
        }
        return out;
    }

    /** El movimiento (pendiente o pago) de una fecha, si ya existe. */
    static Movement movimientoDe(Fecha f) {
        if (f.movimientoId() == null) return null;
        for (Movement m : f.l().porClave().values()) {
            if (f.movimientoId().equals(m.getId())) return m;
        }
        return null;
    }

    /**
     * Quien paga una fecha: el dueno de su pendiente si existe (pudo pasarse a
     * la pareja), si no el del programado. Es la UNICA definicion: la usan el
     * estado del periodo, la quincena y las responsabilidades.
     */
    static Long pagadorEfectivo(Linea l, Fecha f) {
        Movement m = movimientoDe(f);
        return m != null && m.getUserId() != null ? m.getUserId() : l.pagador();
    }

    /**
     * Con que ahorro se paga una fecha (o null): manda su movimiento si ya
     * existe —a ese pendiente se le pudo quitar o poner el ahorro—, y si no,
     * el programado.
     */
    static Long fondoDe(Fecha f) {
        Movement m = movimientoDe(f);
        return m != null ? m.getFundedFromCategoryId() : f.l().p().getFundedFromCategoryId();
    }

    private Map<String, Object> aMapa(Fecha f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scheduledMovementId", f.l().p().getId());
        m.put("movementId", f.movimientoId());
        m.put("name", f.l().p().getName());
        m.put("date", f.fecha().toString());
        m.put("amount", f.monto());
        m.put("status", f.estado());
        m.put("released", f.liberado());
        m.put("kind", f.l().clase().name());
        m.put("income", f.l().ingreso());
        m.put("categoryId", f.l().cat().getId());
        m.put("categoryName", f.l().cat().getName());
        m.put("categoryIcon", f.l().cat().getIcon());
        m.put("categoryColor", f.l().cat().getColor());
        m.put("shared", f.l().compartida());
        Long pagador = pagadorEfectivo(f.l(), f);
        m.put("payerUserId", pagador);
        m.put("payerName", hogares.apodoDe(pagador));
        m.put("notes", f.l().p().getNotes());
        m.put("periodKey", f.clave() != null ? f.clave().toString() : null);
        if (f.l().clase() == ScheduledKind.PROVISION) {
            m.put("baseAmount", f.base());
            m.put("adjusted", f.ajustada());
        }
        return m;
    }

    /** Un "por pagar" anotado a mano, con la misma forma que una fecha del plan. */
    private Map<String, Object> aMapa(Movement mov, Category cat, LocalDate hoy) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scheduledMovementId", null);
        m.put("movementId", mov.getId());
        m.put("name", mov.getDescription() != null && !mov.getDescription().isBlank() ? mov.getDescription() : cat.getName());
        m.put("date", mov.getDate().toString());
        m.put("amount", Computables.importe(mov));
        m.put("status", mov.getDate().isBefore(hoy) ? "VENCIDO" : "PENDIENTE");
        m.put("released", BigDecimal.ZERO);
        m.put("kind", ScheduledKind.PAYMENT.name());
        m.put("income", false);
        m.put("categoryId", cat.getId());
        m.put("categoryName", cat.getName());
        m.put("categoryIcon", cat.getIcon());
        m.put("categoryColor", cat.getColor());
        m.put("shared", cat.getHouseholdId() != null);
        m.put("payerUserId", mov.getUserId());
        m.put("payerName", hogares.apodoDe(mov.getUserId()));
        m.put("notes", null);
        m.put("periodKey", null);
        return m;
    }

    private static BigDecimal suma(Collection<Fecha> l) {
        return l.stream().map(Fecha::monto).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // ========================================================================
    // MI QUINCENA

    /**
     * El plan de la quincena en curso y de la siguiente para quien pregunta.
     *
     * Una "quincena" va de un dia de pago al dia antes del siguiente. Los dias
     * de pago salen de MIS ingresos programados: a Samy le pagan el 1 y el 15,
     * y a Anderson una vez al mes, asi que su "quincena" es el mes entero y la
     * pantalla lo dice. No hay dias de pago escritos a mano en ningun sitio.
     */
    @Transactional(readOnly = true)
    public ResultDTO quincena(Long yo, LocalDate referencia) {
        try {
            LocalDate hoy = referencia != null ? referencia : LocalDate.now();
            List<Linea> todas = visibles(yo);
            List<Linea> mias = todas.stream().filter(l -> yo.equals(l.pagador())).collect(Collectors.toList());

            TreeSet<LocalDate> pagos = new TreeSet<>();
            for (Linea l : mias) {
                if (!l.ingreso()) continue;
                fechas(l, hoy.minusDays(70), hoy.plusDays(100), hoy).forEach(f -> pagos.add(f.fecha()));
            }

            LocalDate inicio = Optional.ofNullable(pagos.floor(hoy)).orElse(hoy);
            LocalDate siguiente = pagos.higher(inicio);
            LocalDate fin = siguiente != null ? siguiente.minusDays(1) : inicio.plusMonths(1).minusDays(1);
            /* El pago que ABRE la siguiente quincena es fin+1; el que la cierra
               es el de despues de ese. Con higher(fin) salia el mismo dia de
               apertura y la siguiente quincena duraba cero dias. */
            LocalDate despues = pagos.higher(fin.plusDays(1));
            LocalDate finSiguiente = despues != null ? despues.minusDays(1) : fin.plusMonths(1);

            /* Las ventanas miran TODO lo que veo y se quedan, fecha por fecha,
               con lo que pago yo: el gimnasio que esta vez se le paso a Samy
               sale de su quincena y no de la mia. */
            Map<String, Object> actual = ventana(yo, todas, inicio, fin, hoy);
            Map<String, Object> proxima = ventana(yo, todas, fin.plusDays(1), finSiguiente, hoy);

            // Lo que quedo sin confirmar de antes de esta quincena.
            List<Map<String, Object>> deAntes = new ArrayList<>();
            for (Linea l : todas) {
                if (l.ingreso() || l.clase() == ScheduledKind.PROVISION) continue;
                for (Fecha f : fechas(l, inicio.minusDays(90), inicio.minusDays(1), hoy)) {
                    if ("VENCIDO".equals(f.estado()) && yo.equals(pagadorEfectivo(l, f))) deAntes.add(aMapa(f));
                }
            }

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("today", hoy.toString());
            r.put("payDates", pagos.stream().map(LocalDate::toString).collect(Collectors.toList()));
            r.put("hasIncome", !pagos.isEmpty());
            r.put("current", actual);
            r.put("next", proxima);
            r.put("overdueFromBefore", deAntes);
            r.put("installments", cuotas(mias, hoy));
            r.put("alerts", alertas(yo, todas, hoy, actual));
            return new ResultDTO(r);
        } catch (Exception e) {
            log.error("Error building quincena for user {}: {}", yo, e.getMessage(), e);
            return new ResultDTO(false, "Error building quincena", 500);
        }
    }

    /** El plan de una ventana de fechas: lo que entra, lo que sale y lo que queda. */
    private Map<String, Object> ventana(Long yo, List<Linea> lineas, LocalDate inicio, LocalDate fin, LocalDate hoy) {
        List<Fecha> ingresos = new ArrayList<>(), descuentos = new ArrayList<>(), pagos = new ArrayList<>(),
                ahorro = new ArrayList<>(), provisiones = new ArrayList<>(), delAhorro = new ArrayList<>();
        for (Linea l : lineas) {
            for (Fecha f : fechas(l, inicio, fin, hoy)) {
                if (!yo.equals(pagadorEfectivo(l, f))) continue;
                if (l.ingreso()) ingresos.add(f);
                /* Ola 7.9: lo que se paga con un ahorro ya salio de la quincena
                   en que se aparto; no vuelve a salir de esta. */
                else if (fondoDe(f) != null) delAhorro.add(f);
                else switch (l.clase()) {
                    case DEDUCTION -> descuentos.add(f);
                    case SAVING -> ahorro.add(f);
                    case PROVISION -> provisiones.add(f);
                    default -> pagos.add(f);
                }
            }
        }
        Comparator<Fecha> porFecha = Comparator.comparing(Fecha::fecha).thenComparing(f -> f.l().p().getName());
        List.of(ingresos, descuentos, pagos, ahorro, provisiones, delAhorro).forEach(x -> x.sort(porFecha));

        BigDecimal bruto = suma(ingresos);
        BigDecimal desc = suma(descuentos);
        BigDecimal efectivo = bruto.subtract(desc);
        /* Mis "por pagar" anotados a mano (sin programado) tambien son una
           obligacion de la ventana: el estado del periodo ya los restaba de lo
           libre y la quincena no. Lo que se pagara con un ahorro, no. */
        BigDecimal aMano = BigDecimal.ZERO;
        Map<Long, BigDecimal> aManoPorCategoria = new LinkedHashMap<>();
        List<Map<String, Object>> aManoItems = new ArrayList<>();
        Map<Long, Category> cache = new HashMap<>();
        for (Movement m : movimientos.findByUserIdAndDateBetweenAndConfirmedFalseAndActiveTrue(yo, inicio, fin)) {
            if (!Computables.suma(m) || m.getScheduledMovementId() != null || m.getFundedFromCategoryId() != null) continue;
            Category cat = cache.computeIfAbsent(m.getCategoryId(), id -> categorias.findById(id).orElse(null));
            if (cat == null || cat.getType() == CategoryType.INCOME) continue;
            BigDecimal monto = Computables.importe(m);
            aMano = aMano.add(monto);
            aManoPorCategoria.merge(m.getCategoryId(), monto, BigDecimal::add);
            aManoItems.add(aMapa(m, cat, hoy));
        }
        BigDecimal obligaciones = suma(pagos).add(aMano);
        BigDecimal ahorrado = suma(ahorro);
        BigDecimal separado = suma(provisiones);

        /* LO QUE DE VERDAD SE MOVIO por fuera de lo programado (ola 7.3): antes
           la quincena decia "te sobran 4,2 M" sin restar el mercado, el
           delivery ni nada que no estuviera programado. Ahora resta todo lo que
           yo pague en la ventana (hasta hoy) que no es una fecha del plan, y
           suma lo que me entro suelto. Lo pagado con el ahorro no sale del
           sueldo, y un sub-gasto ya lo cuenta su padre. */
        LocalDate hastaHoy = hoy.isBefore(fin) ? hoy : fin;
        BigDecimal otrosGastos = BigDecimal.ZERO, otrosIngresos = BigDecimal.ZERO;
        Map<Long, BigDecimal> gastoPorCategoria = new LinkedHashMap<>();
        if (!hastaHoy.isBefore(inicio)) {
            for (Movement m : movimientos.findByUserIdAndDateBetweenAndConfirmedTrueAndActiveTrue(yo, inicio, hastaHoy)) {
                if (!Computables.suma(m) || m.getScheduledMovementId() != null || m.getFundedFromCategoryId() != null) continue;
                Category cat = cache.computeIfAbsent(m.getCategoryId(), id -> categorias.findById(id).orElse(null));
                if (cat == null) continue;
                BigDecimal monto = Computables.importe(m);
                if (cat.getType() == CategoryType.INCOME) {
                    otrosIngresos = otrosIngresos.add(monto);
                } else {
                    otrosGastos = otrosGastos.add(monto);
                    gastoPorCategoria.merge(m.getCategoryId(), monto, BigDecimal::add);
                }
            }
        }
        /* La plata separada para una categoria (mercado, carro) se va gastando:
           lo ya gastado en ella no se resta dos veces, solo lo que falta. */
        Map<Long, BigDecimal> separadoPorCategoria = new LinkedHashMap<>();
        provisiones.forEach(f -> separadoPorCategoria.merge(f.l().p().getCategoryId(), nz(f.monto()), BigDecimal::add));
        BigDecimal separadoQueda = BigDecimal.ZERO;
        for (Map.Entry<Long, BigDecimal> e : separadoPorCategoria.entrySet()) {
            /* Una compra de la bolsa que quedo "por pagar" tambien la consume
               (igual que en el estado del periodo): si no, se restaba dos veces. */
            separadoQueda = separadoQueda.add(e.getValue().subtract(gastoPorCategoria.getOrDefault(e.getKey(), BigDecimal.ZERO))
                    .subtract(aManoPorCategoria.getOrDefault(e.getKey(), BigDecimal.ZERO)).max(BigDecimal.ZERO));
        }
        List<Map<String, Object>> otrosPorCategoria = new ArrayList<>();
        gastoPorCategoria.entrySet().stream().sorted(Map.Entry.<Long, BigDecimal>comparingByValue().reversed()).forEach(e -> {
            Category cat = cache.get(e.getKey());
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("categoryId", e.getKey());
            x.put("categoryName", cat != null ? cat.getName() : null);
            x.put("amount", e.getValue());
            otrosPorCategoria.add(x);
        });

        BigDecimal queda = efectivo.add(otrosIngresos).subtract(obligaciones).subtract(ahorrado)
                .subtract(separadoQueda).subtract(otrosGastos);
        BigDecimal pagado = suma(pagos.stream().filter(f -> "PAGADO".equals(f.estado())).collect(Collectors.toList()));

        Map<String, Object> v = new LinkedHashMap<>();
        v.put("start", inicio.toString());
        v.put("end", fin.toString());
        v.put("grossIncome", bruto);
        v.put("deductions", desc);
        v.put("netIncome", efectivo);
        v.put("payments", obligaciones);
        v.put("paymentsPaid", pagado);
        v.put("paymentsLeft", obligaciones.subtract(pagado));
        v.put("savings", ahorrado);
        v.put("provisions", separado);
        v.put("provisionsLeft", separadoQueda);
        v.put("otherIncome", otrosIngresos);
        v.put("otherSpending", otrosGastos);
        v.put("otherSpendingItems", otrosPorCategoria);
        /* Lo que queda despues de pagar, ahorrar y separar: el respaldo. Si sale
           negativo la quincena no alcanza, y se dice con la cifra: no se ajusta
           nada en silencio. */
        v.put("leftover", queda);
        v.put("tight", queda.signum() < 0);
        v.put("incomeItems", ingresos.stream().map(this::aMapa).collect(Collectors.toList()));
        v.put("deductionItems", descuentos.stream().map(this::aMapa).collect(Collectors.toList()));
        List<Map<String, Object>> porPagar = pagos.stream().map(this::aMapa).collect(Collectors.toList());
        porPagar.addAll(aManoItems);
        porPagar.sort(Comparator.comparing(m -> String.valueOf(m.get("date"))));
        v.put("paymentItems", porPagar);
        v.put("savingItems", ahorro.stream().map(this::aMapa).collect(Collectors.toList()));
        v.put("provisionItems", provisiones.stream().map(this::aMapa).collect(Collectors.toList()));
        /* Ola 7.9: lo que se paga con un ahorro se ve, pero no resta de lo que queda. */
        v.put("fromSavings", suma(delAhorro));
        v.put("fromSavingsItems", delAhorro.stream().map(this::aMapa).collect(Collectors.toList()));
        return v;
    }

    /**
     * Las financiaciones: lo que tiene fecha de fin. Cuantas cuotas faltan,
     * cuanto falta en total, cuando termina y cuanto se libera al mes.
     * Al terminar, el programado deja de generar y el historial se queda.
     */
    List<Map<String, Object>> cuotas(List<Linea> mias, LocalDate hoy) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Linea l : mias) {
            if (l.p().getEndDate() == null || l.ingreso()) continue;
            /* Unos dias de margen: con "dia habil anterior" la primera cuota
               puede caer antes del ancla, y con "siguiente", la ultima despues
               del fin. Sin el margen esa cuota no existia para la deuda. */
            List<Fecha> todas = fechas(l, l.p().getStartDate().minusDays(3), l.p().getEndDate().plusDays(3), hoy);
            /* Falta lo que ni se pago ni se libero (lo liberado ya no se debe). */
            List<Fecha> faltan = todas.stream()
                    .filter(f -> !"PAGADO".equals(f.estado()) && !"LIBERADO".equals(f.estado()))
                    .collect(Collectors.toList());
            if (l.p().getEndDate().isBefore(hoy)) {
                /* Ya paso su fecha de fin. Sigue siendo deuda SOLO si le queda
                   un pendiente de verdad sin pagar (la ultima cuota atrasada);
                   antes desaparecia el dia despues del fin aunque se debiera.
                   Las fechas viejas que nunca tuvieron pendiente no cuentan. */
                faltan = faltan.stream().filter(f -> f.movimientoId() != null).collect(Collectors.toList());
                if (faltan.isEmpty()) continue;
            }
            long pagadas = todas.stream().filter(f -> "PAGADO".equals(f.estado())).count();
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("scheduledMovementId", l.p().getId());
            c.put("name", l.p().getName());
            c.put("installmentAmount", l.p().getAmount());
            c.put("totalInstallments", todas.size());
            c.put("paidInstallments", pagadas);
            c.put("remainingInstallments", faltan.size());
            c.put("remainingTotal", suma(faltan));
            c.put("nextDate", faltan.isEmpty() ? null : faltan.get(0).fecha().toString());
            /* Termina con la ultima cuota que falta: si se adelanto una, antes
               que el fin del programado (QA, ola 7.1). */
            c.put("endDate", faltan.isEmpty() ? l.p().getEndDate().toString() : faltan.get(faltan.size() - 1).fecha().toString());
            c.put("monthlyFreed", mensualizado(l.p()));
            c.put("kind", l.clase().name());
            c.put("payerUserId", l.pagador());
            c.put("payerName", hogares.apodoDe(l.pagador()));
            c.put("categoryId", l.cat().getId());
            c.put("categoryName", l.cat().getName());
            c.put("categoryIcon", l.cat().getIcon());
            c.put("categoryColor", l.cat().getColor());
            c.put("shared", l.compartida());
            out.add(c);
        }
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("endDate"))));
        return out;
    }

    static BigDecimal nz(BigDecimal v) { return v != null ? v : BigDecimal.ZERO; }

    /** Lo que un programado pesa en un mes: un bimestral de 150.000 son 75.000. */
    static BigDecimal mensualizado(ScheduledMovement p) {
        BigDecimal a = p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO;
        if (p.getFrequency() == null) return a;
        return switch (p.getFrequency()) {
            case DAILY -> a.multiply(BigDecimal.valueOf(30));
            case WEEKLY -> a.multiply(BigDecimal.valueOf(52)).divide(BigDecimal.valueOf(12), 0, java.math.RoundingMode.HALF_UP);
            case BIWEEKLY -> a.multiply(BigDecimal.valueOf(26)).divide(BigDecimal.valueOf(12), 0, java.math.RoundingMode.HALF_UP);
            case MONTHLY -> a;
            case BIMONTHLY -> a.divide(BigDecimal.valueOf(2), 0, java.math.RoundingMode.HALF_UP);
            case QUARTERLY -> a.divide(BigDecimal.valueOf(3), 0, java.math.RoundingMode.HALF_UP);
            case SEMIANNUAL -> a.divide(BigDecimal.valueOf(6), 0, java.math.RoundingMode.HALF_UP);
            case ANNUAL -> a.divide(BigDecimal.valueOf(12), 0, java.math.RoundingMode.HALF_UP);
        };
    }

    private List<Map<String, Object>> alertas(Long yo, List<Linea> lineas, LocalDate hoy, Map<String, Object> actual) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Linea l : lineas) {
            /* El descuento de nomina lo cobra la empresa sola: avisar que
               "vencio" asusta por algo que nadie tiene que hacer. */
            if (l.ingreso() || l.clase() == ScheduledKind.PROVISION || l.clase() == ScheduledKind.DEDUCTION) continue;
            for (Fecha f : fechas(l, hoy.minusDays(60), hoy.plusDays(DIAS_DE_AVISO), hoy)) {
                /* Avisa a quien paga ESTA fecha (pudo pasarse a la pareja). */
                if (!yo.equals(pagadorEfectivo(l, f))) continue;
                if ("VENCIDO".equals(f.estado())) {
                    out.add(alerta("VENCIDO", f.l().p().getName() + " vencio el " + f.fecha(), f));
                } else if (!"PAGADO".equals(f.estado()) && !"LIBERADO".equals(f.estado()) && !f.fecha().isBefore(hoy)) {
                    out.add(alerta("PROXIMO", f.l().p().getName() + " vence el " + f.fecha(), f));
                }
            }
            if (yo.equals(l.pagador()) && l.p().getEndDate() != null && !l.p().getEndDate().isBefore(hoy)) {
                /* Cuotas que de verdad faltan: lo pagado y lo liberado no. */
                long faltan = fechas(l, hoy, l.p().getEndDate().plusDays(3), hoy).stream()
                        .filter(f -> !"PAGADO".equals(f.estado()) && !"LIBERADO".equals(f.estado())).count();
                if (faltan > 0 && faltan <= 2) {
                    Map<String, Object> a = new LinkedHashMap<>();
                    a.put("type", "CUOTA_TERMINA");
                    a.put("message", l.p().getName() + ": quedan " + faltan + " cuota(s); al terminar se liberan "
                            + mensualizado(l.p()).toPlainString() + " al mes");
                    a.put("scheduledMovementId", l.p().getId());
                    out.add(a);
                }
            }
        }
        if (Boolean.TRUE.equals(actual.get("tight"))) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("type", "QUINCENA_AJUSTADA");
            a.put("message", "Esta quincena no alcanza: faltan "
                    + ((BigDecimal) actual.get("leftover")).negate().toPlainString()
                    + ". Revisa que provision se puede mover sin incumplir un vencimiento.");
            out.add(a);
        }
        return out;
    }

    private Map<String, Object> alerta(String tipo, String mensaje, Fecha f) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("type", tipo);
        a.put("message", mensaje);
        a.put("scheduledMovementId", f.l().p().getId());
        a.put("movementId", f.movimientoId());
        a.put("date", f.fecha().toString());
        a.put("amount", f.monto());
        return a;
    }

    // ========================================================================
    // CALENDARIO

    /** Todas las fechas visibles para mi entre dos dias, agrupables por dia. */
    @Transactional(readOnly = true)
    public ResultDTO calendario(Long yo, LocalDate desde, LocalDate hasta) {
        try {
            LocalDate hoy = LocalDate.now();
            LocalDate d = desde != null ? desde : hoy.withDayOfMonth(1);
            LocalDate h = hasta != null ? hasta : d.plusMonths(1).minusDays(1);
            if (h.isAfter(d.plusDays(400))) h = d.plusDays(400);
            List<Map<String, Object>> items = new ArrayList<>();
            for (Linea l : visibles(yo)) {
                for (Fecha f : fechas(l, d, h, hoy)) items.add(aMapa(f));
            }
            items.sort(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("date")))
                    .thenComparing(m -> String.valueOf(m.get("name"))));
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("from", d.toString());
            r.put("to", h.toString());
            r.put("items", items);
            return new ResultDTO(r);
        } catch (Exception e) {
            log.error("Error building calendar: {}", e.getMessage(), e);
            return new ResultDTO(false, "Error building calendar", 500);
        }
    }

    // ========================================================================
    // RESPONSABILIDADES DEL HOGAR

    /**
     * Quien paga que en el periodo de presupuesto. De los demas solo cuenta lo
     * de categorias COMPARTIDAS: lo privado de otro no se suma ni se nombra.
     */
    @Transactional(readOnly = true)
    public ResultDTO responsabilidades(Long yo, Integer diaDeCorte, LocalDate referencia) {
        try {
            LocalDate ref = referencia != null ? referencia : LocalDate.now();
            int dia = diaDeCorte != null ? diaDeCorte : 1;
            LocalDate inicio = PeriodUtils.getStartOfPeriod(dia, ref);
            LocalDate fin = PeriodUtils.getEndOfPeriod(dia, inicio);
            LocalDate hoy = LocalDate.now();

            Map<Long, List<Fecha>> porPersona = new LinkedHashMap<>();
            for (Long id : hogares.companerosDeHogar(yo)) porPersona.put(id, new ArrayList<>());
            for (Linea l : visibles(yo)) {
                if (!l.compartida() && !yo.equals(l.pagador())) continue;
                /* Cada fecha va con quien la paga ESTA vez: si el pendiente se
                   paso a la pareja, ya es de ella. */
                for (Fecha f : fechas(l, inicio, fin, hoy)) {
                    porPersona.computeIfAbsent(pagadorEfectivo(l, f), k -> new ArrayList<>()).add(f);
                }
            }

            List<Map<String, Object>> personas = new ArrayList<>();
            BigDecimal comunTotal = BigDecimal.ZERO;
            for (Map.Entry<Long, List<Fecha>> e : porPersona.entrySet()) {
                List<Fecha> f = e.getValue();
                List<Fecha> ingresos = f.stream().filter(x -> x.l().ingreso()).collect(Collectors.toList());
                List<Fecha> salidas = f.stream().filter(x -> !x.l().ingreso()).collect(Collectors.toList());
                List<Fecha> comunes = salidas.stream().filter(x -> x.l().compartida()).collect(Collectors.toList());
                Map<String, BigDecimal> porClase = new LinkedHashMap<>();
                for (ScheduledKind k : ScheduledKind.values()) {
                    porClase.put(k.name(), suma(comunes.stream().filter(x -> x.l().clase() == k).collect(Collectors.toList())));
                }
                BigDecimal comun = suma(comunes);
                comunTotal = comunTotal.add(comun);
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("userId", e.getKey());
                p.put("name", hogares.apodoDe(e.getKey()));
                p.put("isMe", yo.equals(e.getKey()));
                p.put("income", suma(ingresos.stream().filter(x -> x.l().compartida() || yo.equals(e.getKey())).collect(Collectors.toList())));
                p.put("sharedTotal", comun);
                p.put("sharedByKind", porClase);
                p.put("sharedPaid", suma(comunes.stream().filter(x -> "PAGADO".equals(x.estado())).collect(Collectors.toList())));
                p.put("items", salidas.stream().filter(x -> x.l().compartida() || yo.equals(e.getKey()))
                        .sorted(Comparator.comparing(Fecha::fecha)).map(this::aMapa).collect(Collectors.toList()));
                personas.add(p);
            }
            for (Map<String, Object> p : personas) {
                BigDecimal mio = (BigDecimal) p.get("sharedTotal");
                p.put("sharePct", comunTotal.signum() > 0
                        ? mio.multiply(BigDecimal.valueOf(100)).divide(comunTotal, 1, java.math.RoundingMode.HALF_UP)
                        : BigDecimal.ZERO);
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("periodStart", inicio.toString());
            r.put("periodEnd", fin.toString());
            r.put("sharedTotal", comunTotal);
            r.put("people", personas);
            return new ResultDTO(r);
        } catch (Exception e) {
            log.error("Error building responsibilities: {}", e.getMessage(), e);
            return new ResultDTO(false, "Error building responsibilities", 500);
        }
    }

    // ========================================================================
    // PROYECCION

    /**
     * Los proximos N periodos de presupuesto para mi: lo que entra, lo que
     * sale por clase y lo que queda, y que cuotas terminan en cada uno. Asi se
     * ve como mejora la disponibilidad a medida que se acaban los creditos.
     */
    @Transactional(readOnly = true)
    public ResultDTO proyeccion(Long yo, Integer diaDeCorte, int periodos) {
        try {
            int dia = diaDeCorte != null ? diaDeCorte : 1;
            int n = Math.max(1, Math.min(periodos, 12));
            LocalDate hoy = LocalDate.now();
            List<Linea> todas = visibles(yo);
            List<Linea> mias = todas.stream().filter(l -> yo.equals(l.pagador())).collect(Collectors.toList());
            List<Map<String, Object>> out = new ArrayList<>();
            LocalDate inicio = PeriodUtils.getStartOfPeriod(dia, hoy);
            for (int i = 0; i < n; i++) {
                LocalDate fin = PeriodUtils.getEndOfPeriod(dia, inicio);
                Map<String, Object> v = ventana(yo, todas, inicio, fin, hoy);
                v.keySet().removeIf(k -> k.endsWith("Items"));
                List<String> terminan = new ArrayList<>();
                BigDecimal libera = BigDecimal.ZERO;
                for (Linea l : mias) {
                    LocalDate f = l.p().getEndDate();
                    if (f != null && !f.isBefore(inicio) && !f.isAfter(fin)) {
                        terminan.add(l.p().getName());
                        libera = libera.add(mensualizado(l.p()));
                    }
                }
                v.put("endingInstallments", terminan);
                v.put("freedNextPeriod", libera);
                out.add(v);
                inicio = fin.plusDays(1);
            }
            return new ResultDTO(out);
        } catch (Exception e) {
            log.error("Error building projection: {}", e.getMessage(), e);
            return new ResultDTO(false, "Error building projection", 500);
        }
    }
}
