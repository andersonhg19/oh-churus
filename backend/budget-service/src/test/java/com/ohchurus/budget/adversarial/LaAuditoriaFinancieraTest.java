package com.ohchurus.budget.adversarial;

import com.fasterxml.jackson.databind.JsonNode;
import com.ohchurus.budget.entity.Movement;
import com.ohchurus.budget.enums.CategoryType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Auditoria financiera del 2026-12-05: las costuras entre el plan y los
 * movimientos. En el caso normal las cifras ya cuadraban; lo que fallaba era
 * lo que se sale del caso normal: un pendiente borrado, uno que esta vez paga
 * la pareja, uno al que se le quito el ahorro, una deuda que paso su fecha de
 * fin, un error al editar.
 *
 * Los escenarios del pasado usan octubre de 2026 con corte 28 (del 28-sep al
 * 27-oct); los que dependen de "hoy" (las deudas vivas) se arman desde hoy.
 */
@SpringBootTest
@DisplayName("Auditoria financiera: omitidos, reasignados, ahorro, deudas y errores que no guardan")
class LaAuditoriaFinancieraTest extends EscenarioFinanciero {

    static final LocalDate REF = LocalDate.of(2026, 10, 10);
    static final LocalDate ANCLA = LocalDate.of(2026, 9, 1);
    static final LocalDate OCT = LocalDate.of(2026, 10, 1);

    Long salario, casa, mercado, ahorro, deuda;

    @BeforeEach
    void montar() {
        salario = cat(ANDY, "Salario", CategoryType.INCOME, hogar);
        casa = cat(ANDY, "Casa", CategoryType.EXPENSE, hogar);
        mercado = cat(ANDY, "Mercado", CategoryType.EXPENSE, hogar);
        ahorro = cat(ANDY, "Ahorro", CategoryType.EXPENSE, hogar);
        deuda = cat(ANDY, "Deuda", CategoryType.EXPENSE, hogar);
    }

    JsonNode quincena(Long quien, LocalDate ref) throws Exception {
        return ok(pedir(quien, "/v1/plan/quincena", "{\"referenceDate\":\"" + ref + "\"}")).path("current");
    }

    JsonNode deudas(Long quien, LocalDate ref) throws Exception {
        return ok(pedir(quien, "/v1/debts/all", "{\"referenceDate\":\"" + ref + "\"}"));
    }

    static JsonNode prestamo(JsonNode deudas, Long id) {
        for (JsonNode d : deudas.path("loans")) if (d.path("scheduledMovementId").asLong() == id) return d;
        return null;
    }

    // ------------------------------------------------------------ omitidos

    @Test
    @DisplayName("un pendiente borrado (omitir este mes) deja de pedirse: ni por pagar, ni vencido, ni en la quincena")
    void loOmitidoNoSeSiguePidiendo() throws Exception {
        Long gimnasio = programar(ANDY, programado("Gimnasio", casa, "150000", "MONTHLY", ANCLA, 5, "PAYMENT", null));
        Long pendiente = movimientos.save(base(ANDY, casa, "150000", LocalDate.of(2026, 10, 5), false, gimnasio, OCT)).getId();
        assertThat(t(hogarEn(ANDY, REF), "toPay")).isEqualByComparingTo("150000");

        ok(pedir(ANDY, "/v1/movements/delete/" + pendiente, null));

        JsonNode e = hogarEn(ANDY, REF);
        assertThat(t(e, "toPay")).as("lo omitido ya no esta por pagar").isEqualByComparingTo("0");
        assertThat(e.path("compliance").path("billsOverdue").asInt()).isZero();
        assertThat(itemsDe(e, gimnasio)).as("ni aparece como previsto o vencido").isEmpty();
        assertThat(num(quincena(ANDY, OCT).path("payments"))).isEqualByComparingTo("0");
        /* El mes siguiente vuelve solo: omitir es de UNA vez. */
        assertThat(t(hogarEn(ANDY, REF.plusMonths(1)), "toPay")).isEqualByComparingTo("150000");
    }

    @Test
    @DisplayName("un ingreso omitido deja de esperarse")
    void elIngresoOmitidoNoSeEspera() throws Exception {
        Long sueldo = programar(ANDY, programado("Sueldo", salario, "3000000", "MONTHLY", ANCLA, 1, null, null));
        Movement m = base(ANDY, salario, "3000000", OCT, false, sueldo, OCT);
        m.setActive(false);
        movimientos.save(m);
        assertThat(t(hogarEn(ANDY, REF), "incomeExpected")).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("adelantar una cuota no tropieza con una cuota omitida: adelanta la ultima que si falta")
    void adelantarConUnaOmitida() throws Exception {
        LocalDate ancla = hoy().withDayOfMonth(1).plusMonths(1).withDayOfMonth(5);
        Long credito = programar(ANDY, programado("Credito", deuda, "400000", "MONTHLY", ancla, 5, "PAYMENT",
                "\"durationMonths\":3"));
        LocalDate ultimaClave = ancla.plusMonths(2).withDayOfMonth(1);
        Movement omitida = base(ANDY, deuda, "400000", ancla.plusMonths(2), false, credito, ultimaClave);
        omitida.setActive(false);
        movimientos.save(omitida);

        assertThat(prestamo(deudas(ANDY, hoy()), credito).path("remainingInstallments").asInt())
                .as("la omitida no se debe").isEqualTo(2);
        JsonNode r = pedir(ANDY, "/v1/debts/advance/" + credito, null);
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        assertThat(vivosDe(credito)).hasSize(1);
        assertThat(vivosDe(credito).get(0).getPeriodStart()).isEqualTo(ancla.plusMonths(1).withDayOfMonth(1));
        assertThat(prestamo(deudas(ANDY, hoy()), credito).path("remainingInstallments").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("adelantar una cuota de una deuda que se paga con el ahorro: sale del ahorro, y sin saldo no se adelanta")
    void adelantarConElAhorro() throws Exception {
        LocalDate ancla = hoy().withDayOfMonth(1).plusMonths(1).withDayOfMonth(5);
        Long credito = programar(ANDY, programado("Credito", deuda, "400000", "MONTHLY", ancla, 5, "PAYMENT",
                "\"durationMonths\":3,\"fundedFromCategoryId\":" + ahorro));

        JsonNode sinSaldo = pedir(ANDY, "/v1/debts/advance/" + credito, null);
        assertThat(sinSaldo.path("correct").asBoolean()).as("el ahorro esta vacio").isFalse();
        assertThat(vivosDe(credito)).as("no se adelanto nada").isEmpty();

        mov(ANDY, ahorro, "500000", hoy(), true);
        JsonNode r = pedir(ANDY, "/v1/debts/advance/" + credito, null);
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        Movement adelantada = movimientos.findById(r.path("object").path("movementId").asLong()).orElseThrow();
        assertThat(adelantada.getFundedFromCategoryId()).as("la cuota sale del ahorro, no del sueldo").isEqualTo(ahorro);
    }

    // ------------------------------------------------------------ deudas

    @Test
    @DisplayName("una deuda que paso su fecha de fin sigue siendo deuda mientras le quede una cuota sin pagar")
    void laDeudaVencidaSigueDebiendose() throws Exception {
        LocalDate ancla = LocalDate.of(2026, 8, 5);
        Long credito = programar(ANDY, programado("Credito", deuda, "500000", "MONTHLY", ancla, 5, "PAYMENT",
                "\"durationMonths\":3"));
        movimientos.save(base(ANDY, deuda, "500000", ancla, true, credito, LocalDate.of(2026, 8, 1)));
        movimientos.save(base(ANDY, deuda, "500000", ancla.plusMonths(1), true, credito, LocalDate.of(2026, 9, 1)));
        movimientos.save(base(ANDY, deuda, "500000", ancla.plusMonths(2), false, credito, OCT));
        /* Otra igual, de antes de usar la app: nunca tuvo pendientes. No resucita. */
        Long vieja = programar(ANDY, programado("Vieja", deuda, "900000", "MONTHLY", ancla, 5, "PAYMENT",
                "\"durationMonths\":3"));

        JsonNode d = deudas(ANDY, LocalDate.of(2026, 11, 10));
        JsonNode c = prestamo(d, credito);
        assertThat(c).as("termino el 4-nov con la ultima cuota sin pagar: se sigue debiendo").isNotNull();
        assertThat(c.path("remainingInstallments").asInt()).isEqualTo(1);
        assertThat(num(c.path("remainingTotal"))).isEqualByComparingTo("500000");
        assertThat(c.path("paidInstallments").asInt()).isEqualTo(2);
        assertThat(prestamo(d, vieja)).as("fechas viejas sin pendiente no son deuda").isNull();
        assertThat(num(d.path("owedInInstallments"))).isEqualByComparingTo("500000");
    }

    @Test
    @DisplayName("una cuota liberada no cuenta como cuota que falta")
    void laCuotaLiberadaNoFalta() throws Exception {
        LocalDate ancla = hoy().withDayOfMonth(1).plusMonths(1).withDayOfMonth(5);
        Long credito = programar(ANDY, programado("Credito", deuda, "400000", "MONTHLY", ancla, 5, "PAYMENT",
                "\"durationMonths\":3"));
        Long primera = movimientos.save(base(ANDY, deuda, "400000", ancla, false, credito, ancla.withDayOfMonth(1))).getId();
        ok(pedir(ANDY, "/v1/movements/release/" + primera, null));

        JsonNode c = prestamo(deudas(ANDY, hoy()), credito);
        assertThat(c.path("remainingInstallments").asInt()).isEqualTo(2);
        assertThat(num(c.path("remainingTotal"))).isEqualByComparingTo("800000");
        assertThat(c.path("paidInstallments").asInt()).as("liberar no es pagar").isZero();
    }

    // ------------------------------------------------------------ errores que no guardan

    @Test
    @DisplayName("editar un programado con un responsable invalido responde error y NO guarda nada")
    void un400NoGuardaNada() throws Exception {
        Long gimnasio = programar(ANDY, programado("Gimnasio", casa, "150000", "MONTHLY", ANCLA, 5, "PAYMENT", null));
        JsonNode r = pedir(ANDY, "/v1/scheduled/save", programado("Otro nombre", mercado, "180000", "MONTHLY",
                ANCLA.plusMonths(1), 9, "PAYMENT", "\"id\":" + gimnasio + ",\"payerUserId\":" + EXTRANO));
        assertThat(r.path("correct").asBoolean()).isFalse();
        var p = programados.findById(gimnasio).orElseThrow();
        assertThat(p.getAmount()).isEqualByComparingTo("150000");
        assertThat(p.getName()).isEqualTo("Gimnasio");
        assertThat(p.getCategoryId()).isEqualTo(casa);
        assertThat(p.getDayOfMonth()).isEqualTo(5);
        assertThat(p.getStartDate()).isEqualTo(ANCLA);
    }

    @Test
    @DisplayName("editar un programado con un ahorro invalido tampoco guarda")
    void elAhorroInvalidoNoGuarda() throws Exception {
        Long gimnasio = programar(ANDY, programado("Gimnasio", casa, "150000", "MONTHLY", ANCLA, 5, "PAYMENT", null));
        JsonNode r = pedir(ANDY, "/v1/scheduled/save", programado("Gimnasio", casa, "180000", "MONTHLY",
                ANCLA, 5, "SAVING", "\"id\":" + gimnasio + ",\"fundedFromCategoryId\":" + ahorro));
        assertThat(r.path("correct").asBoolean()).as("solo un pago se paga con un ahorro").isFalse();
        assertThat(programados.findById(gimnasio).orElseThrow().getAmount()).isEqualByComparingTo("150000");
    }

    // ------------------------------------------------------------ pagar con el ahorro

    @Test
    @DisplayName("confirmar un pendiente pagado con un ahorro no deja el ahorro en negativo")
    void confirmarConAhorroSinSaldo() throws Exception {
        mov(ANDY, ahorro, "300000", LocalDate.of(2026, 9, 5), true);
        Movement cuota = base(ANDY, deuda, "500000", LocalDate.of(2026, 10, 5), false, null, null);
        cuota.setFundedFromCategoryId(ahorro);
        Long id = movimientos.save(cuota).getId();

        JsonNode r = pedir(ANDY, "/v1/movements/confirm/" + id, "{}");
        assertThat(r.path("correct").asBoolean()).as("hay 300.000 y se piden 500.000").isFalse();
        assertThat(movimientos.findById(id).orElseThrow().getConfirmed()).isFalse();
        assertThat(pedir(ANDY, "/v1/movements/confirm/" + id, "{\"amount\":600000}").path("correct").asBoolean()).isFalse();
        assertThat(movimientos.findById(id).orElseThrow().getAmount()).as("el intento fallido no cambia el valor")
                .isEqualByComparingTo("500000");

        JsonNode bien = pedir(ANDY, "/v1/movements/confirm/" + id, "{\"amount\":300000}");
        assertThat(bien.path("correct").asBoolean()).as(bien.toString()).isTrue();
    }

    @Test
    @DisplayName("en lote, dos pagos con el mismo ahorro no pueden sacar entre los dos mas de lo que hay")
    void elLoteTampocoSeLoGasta() throws Exception {
        mov(ANDY, ahorro, "300000", LocalDate.of(2026, 9, 5), true);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            Movement cuota = base(ANDY, deuda, "200000", LocalDate.of(2026, 10, 5 + i), false, null, null);
            cuota.setFundedFromCategoryId(ahorro);
            ids.add(movimientos.save(cuota).getId());
        }
        JsonNode r = pedir(ANDY, "/v1/movements/confirm-batch",
                "{\"items\":[{\"id\":" + ids.get(0) + "},{\"id\":" + ids.get(1) + "}]}");
        assertThat(r.path("correct").asBoolean()).isFalse();
        for (Long id : ids) {
            assertThat(movimientos.findById(id).orElseThrow().getConfirmed()).as("todo o nada").isFalse();
        }
        assertThat(pedir(ANDY, "/v1/movements/confirm-batch", "{\"items\":[{\"id\":" + ids.get(0) + "}]}")
                .path("correct").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("el ahorro con que se paga lo dice el pendiente si existe, y si no el programado")
    void elFondoLoDiceElPendiente() throws Exception {
        mov(ANDY, ahorro, "1000000", LocalDate.of(2026, 9, 5), true);
        Long conFondo = programar(ANDY, programado("Seguro", casa, "300000", "MONTHLY", ANCLA, 5, "PAYMENT",
                "\"fundedFromCategoryId\":" + ahorro));
        assertThat(t(hogarEn(ANDY, REF), "toPay")).as("sin pendiente manda el programado: sale del ahorro")
                .isEqualByComparingTo("0");
        /* A ESTE pendiente se le quito el ahorro: sale de lo del mes. */
        movimientos.save(base(ANDY, casa, "300000", LocalDate.of(2026, 10, 5), false, conFondo, OCT));
        assertThat(t(hogarEn(ANDY, REF), "toPay")).isEqualByComparingTo("300000");

        /* Al reves: el programado no tiene ahorro, pero este pendiente si. */
        Long sinFondo = programar(ANDY, programado("Arreglo", deuda, "200000", "MONTHLY", ANCLA, 6, "PAYMENT", null));
        Movement p = base(ANDY, deuda, "200000", LocalDate.of(2026, 10, 6), false, sinFondo, OCT);
        p.setFundedFromCategoryId(ahorro);
        movimientos.save(p);
        assertThat(t(hogarEn(ANDY, REF), "toPay")).as("el arreglo sale del ahorro: no suma").isEqualByComparingTo("300000");
        assertThat(num(quincena(ANDY, OCT).path("payments"))).as("la quincena dice lo mismo").isEqualByComparingTo("300000");
    }

    @Test
    @DisplayName("el % de ejecucion total no cuenta lo pagado con el ahorro, igual que el de la categoria")
    void laEjecucionSinLoDelAhorro() throws Exception {
        LocalDate ini = inicio(CORTE, REF);
        asignar(casa, hogar, ANDY, ini, fin(CORTE, ini), "2000000");
        mov(ANDY, casa, "1000000", LocalDate.of(2026, 10, 2), true);
        Movement arreglo = base(ANDY, casa, "800000", LocalDate.of(2026, 10, 4), true, null, null);
        arreglo.setFundedFromCategoryId(ahorro);
        movimientos.save(arreglo);
        JsonNode e = hogarEn(ANDY, REF);
        assertThat(categoria(e, casa).path("executionPct").asDouble()).isEqualTo(50.0);
        assertThat(e.path("totals").path("executionPct").asDouble()).isEqualTo(50.0);
    }

    // ------------------------------------------------------------ ahorro o gasto

    @Test
    @DisplayName("una categoria no cambia de ahorro a gasto segun el mes")
    void laClaseDeLaCategoriaNoDependeDelMes() throws Exception {
        programar(ANDY, programado("Ahorro viaje", ahorro, "500000", "MONTHLY", ANCLA, 5, "SAVING", null));
        programar(ANDY, programado("Seguro del viaje", ahorro, "100000", "ANNUAL", LocalDate.of(2026, 10, 15), 15, "PAYMENT", null));
        String septiembre = categoria(hogarEn(ANDY, LocalDate.of(2026, 9, 10)), ahorro).path("kind").asText();
        String octubre = categoria(hogarEn(ANDY, REF), ahorro).path("kind").asText();
        assertThat(septiembre).as("el mes sin el pago anual y el mes con el").isEqualTo(octubre);
        assertThat(octubre).as("mezcla ahorro y pago: es de gasto, siempre").isEqualTo("EXPENSE");
    }

    // ------------------------------------------------------------ historial

    @Test
    @DisplayName("el historial con corte 31 no se salta ningun periodo")
    void elHistorialConCorte31() throws Exception {
        JsonNode h = ok(pedir(ANDY, "/v1/estado/historial",
                "{\"budgetStartDay\":31,\"referenceDate\":\"2027-03-15\",\"periods\":4}"));
        JsonNode periodos = h.path("periods");
        assertThat(periodos).hasSize(4);
        for (int i = 1; i < periodos.size(); i++) {
            LocalDate finAnterior = LocalDate.parse(periodos.get(i - 1).path("periodEnd").asText());
            LocalDate inicioDeEste = LocalDate.parse(periodos.get(i).path("periodStart").asText());
            assertThat(inicioDeEste).as("periodos seguidos, sin huecos ni repetidos").isEqualTo(finAnterior.plusDays(1));
        }
        assertThat(LocalDate.parse(periodos.get(3).path("periodEnd").asText())).isAfterOrEqualTo(LocalDate.of(2027, 3, 15));
    }

    // ------------------------------------------------------------ quincena

    @Test
    @DisplayName("la quincena le cobra el pendiente a quien lo paga esta vez")
    void laQuincenaSigueAlQuePaga() throws Exception {
        Long gimnasio = programar(ANDY, programado("Gimnasio", casa, "150000", "MONTHLY", ANCLA, 5, "PAYMENT", null));
        /* Esta vez lo paga Samy: el pendiente esta a su nombre. */
        movimientos.save(base(SAMY, casa, "150000", LocalDate.of(2026, 10, 5), false, gimnasio, OCT));

        assertThat(num(quincena(ANDY, OCT).path("payments"))).as("a Andy ya no le toca").isEqualByComparingTo("0");
        JsonNode deSamy = quincena(SAMY, OCT);
        assertThat(num(deSamy.path("payments"))).as("a Samy si").isEqualByComparingTo("150000");
        assertThat(deSamy.path("paymentItems").get(0).path("payerUserId").asLong()).isEqualTo(SAMY);
        /* Y coincide con el estado del periodo de cada uno. */
        assertThat(t(estado(SAMY, CORTE, REF, "PERSONA", SAMY), "toPay")).isEqualByComparingTo("150000");
        assertThat(t(estado(ANDY, CORTE, REF, "PERSONA", ANDY), "toPay")).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("la quincena resta mis 'por pagar' anotados a mano, y una compra de la bolsa por pagar la consume")
    void laQuincenaVeLoAnotadoAMano() throws Exception {
        programar(ANDY, programado("Mercado", mercado, "400000", "MONTHLY", ANCLA, 1, "PROVISION", null));
        mov(ANDY, casa, "250000", LocalDate.of(2026, 10, 10), false);
        mov(ANDY, mercado, "100000", LocalDate.of(2026, 10, 12), false);
        mov(SAMY, casa, "999000", LocalDate.of(2026, 10, 11), false);

        JsonNode q = quincena(ANDY, OCT);
        assertThat(num(q.path("payments"))).as("el mecanico y la compra por pagar; lo de Samy no")
                .isEqualByComparingTo("350000");
        assertThat(q.path("paymentItems")).hasSize(2);
        assertThat(num(q.path("provisionsLeft"))).as("la compra por pagar ya consumio la bolsa")
                .isEqualByComparingTo("300000");
        assertThat(num(q.path("leftover"))).isEqualByComparingTo("-650000");
        /* La misma cuenta que el estado del periodo. */
        JsonNode e = estado(ANDY, CORTE, REF, "PERSONA", ANDY);
        assertThat(t(e, "toPay").add(t(e, "provisionsLeft"))).isEqualByComparingTo("650000");
    }
}
