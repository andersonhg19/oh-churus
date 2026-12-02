package com.ohchurus.budget.coherencia;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ohchurus.budget.entity.Category;
import com.ohchurus.budget.entity.Household;
import com.ohchurus.budget.entity.HouseholdMember;
import com.ohchurus.budget.enums.CategoryType;
import com.ohchurus.budget.repository.BudgetAllocationRepository;
import com.ohchurus.budget.repository.CategoryRepository;
import com.ohchurus.budget.repository.HouseholdMemberRepository;
import com.ohchurus.budget.repository.HouseholdRepository;
import com.ohchurus.budget.repository.MovementRepository;
import com.ohchurus.budget.repository.ScheduledMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * El plan de la quincena con el caso real que lo motivo: a Samy le pagan el 1
 * y el 15, el computador se lo descuentan de la nomina, el mercado es plata que
 * se separa y no un pago, y Anderson tiene cosas en su categoria privada que
 * Samy no puede ver ni sumar.
 */
@SpringBootTest
@DisplayName("Plan de la quincena: nada se cuenta dos veces y lo privado no se filtra")
class ElPlanDeLaQuincenaTest {

    private static final Long ANDY = 1L;
    private static final Long SAMY = 2L;
    private static final String HOY = "2026-11-05";

    @Autowired private WebApplicationContext contexto;
    @Autowired private MovementRepository movimientos;
    @Autowired private CategoryRepository categorias;
    @Autowired private HouseholdRepository hogares;
    @Autowired private HouseholdMemberRepository miembros;
    @Autowired private BudgetAllocationRepository asignaciones;
    @Autowired private ScheduledMovementRepository programados;
    @Value("${secret}") private String secreto;

    private final ObjectMapper json = new ObjectMapper();
    private MockMvc mvc;
    private Long salario, deuda, mercado, salud, casa, suscripcion, personalAndy;
    private Long provisionMercado;

    @BeforeEach
    void montar() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
        movimientos.deleteAll();
        asignaciones.deleteAll();
        programados.deleteAll();
        categorias.deleteAll();
        miembros.deleteAll();
        hogares.deleteAll();

        Household h = hogares.save(Household.builder().name("Familia").active(true).build());
        miembros.save(HouseholdMember.builder().householdId(h.getId()).userId(ANDY).role("OWNER")
                .displayName("Andy").active(true).build());
        miembros.save(HouseholdMember.builder().householdId(h.getId()).userId(SAMY).role("MEMBER")
                .displayName("Samy").active(true).build());

        salario = cat("Salario", CategoryType.INCOME, h.getId());
        deuda = cat("Deuda", CategoryType.EXPENSE, h.getId());
        mercado = cat("Mercado", CategoryType.EXPENSE, h.getId());
        salud = cat("Salud", CategoryType.EXPENSE, h.getId());
        casa = cat("Casa", CategoryType.EXPENSE, h.getId());
        suscripcion = cat("Suscripcion", CategoryType.EXPENSE, h.getId());
        personalAndy = cat("Personal Andy", CategoryType.EXPENSE, null);

        programar(SAMY, "Salario Samy Q1", salario, "3300000", 1, null, null, null);
        programar(SAMY, "Salario Samy Q2", salario, "3300000", 15, null, null, null);
        programar(SAMY, "Computador Q1", deuda, "500000", 1, "DEDUCTION", 7, null);
        programar(SAMY, "Computador Q2", deuda, "500000", 15, "DEDUCTION", 7, null);
        provisionMercado = programar(SAMY, "Mercado principal", mercado, "600000", 1, "PROVISION", null, null);
        programar(SAMY, "Gym", salud, "160000", 1, "PAYMENT", null, null);
        programar(SAMY, "Seguridad social", salud, "510000", 25, "PAYMENT", null, null);
        // Lo crea Andy, pero lo paga Samy: tiene que salir en el plan de ella.
        programar(ANDY, "Plan celular Samy", suscripcion, "30000", 1, "PAYMENT", null, SAMY);
        programar(ANDY, "Arriendo", casa, "2300000", 1, "PAYMENT", null, null);
        // Privado de Andy: Samy no lo ve en ningun sitio.
        programar(ANDY, "Gasto secreto", personalAndy, "999000", 3, "PAYMENT", null, null);
    }

    private Long cat(String nombre, CategoryType tipo, Long hogar) {
        return categorias.save(Category.builder().userId(ANDY).name(nombre).type(tipo)
                .householdId(hogar).active(true).build()).getId();
    }

    private Long programar(Long quien, String nombre, Long categoria, String monto, int dia,
                           String clase, Integer meses, Long pagador) throws Exception {
        String cuerpo = "{\"name\":\"" + nombre + "\",\"categoryId\":" + categoria + ",\"amount\":" + monto
                + ",\"frequency\":\"MONTHLY\",\"startDate\":\"2026-11-01\",\"dayOfMonth\":" + dia
                + (clase != null ? ",\"kind\":\"" + clase + "\"" : "")
                + (meses != null ? ",\"durationMonths\":" + meses : "")
                + (pagador != null ? ",\"payerUserId\":" + pagador : "") + "}";
        JsonNode r = pedir(quien, "/v1/scheduled/save", cuerpo);
        assertThat(r.path("correct").asBoolean()).as("no se pudo programar " + nombre + ": " + r).isTrue();
        return r.path("object").path("id").asLong();
    }

    private String tokenDe(Long quien) {
        return "Bearer " + JWT.create().withSubject("u" + quien + "@ohchurus.com")
                .withClaim("userId", quien)
                .withExpiresAt(new Date(System.currentTimeMillis() + 3_600_000))
                .sign(Algorithm.HMAC256(secreto));
    }

    private JsonNode pedir(Long quien, String ruta, String cuerpo) throws Exception {
        String r = mvc.perform(post(ruta).header("Authorization", tokenDe(quien))
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo == null ? "{}" : cuerpo))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(r);
    }

    private static BigDecimal num(JsonNode n) {
        return new BigDecimal(n.asText());
    }

    private static List<String> nombres(JsonNode lista) {
        List<String> out = new ArrayList<>();
        lista.forEach(i -> out.add(i.path("name").asText()));
        return out;
    }

    @Test
    @DisplayName("la quincena del 1 de Samy: el descuento resta del ingreso y el mercado se separa")
    void primeraQuincenaDeSamy() throws Exception {
        JsonNode q = pedir(SAMY, "/v1/plan/quincena", "{\"referenceDate\":\"" + HOY + "\"}").path("object");
        JsonNode v = q.path("current");

        assertThat(v.path("start").asText()).isEqualTo("2026-11-01");
        assertThat(v.path("end").asText()).as("la quincena termina el dia antes del siguiente pago").isEqualTo("2026-11-14");
        assertThat(num(v.path("grossIncome"))).isEqualByComparingTo("3300000");
        assertThat(num(v.path("deductions"))).isEqualByComparingTo("500000");
        assertThat(num(v.path("netIncome"))).isEqualByComparingTo("2800000");
        assertThat(num(v.path("payments")))
                .as("Gym + el plan que creo Andy pero paga Samy; el computador NO va aqui")
                .isEqualByComparingTo("190000");
        assertThat(num(v.path("provisions"))).isEqualByComparingTo("600000");
        assertThat(num(v.path("leftover"))).isEqualByComparingTo("2010000");
        assertThat(nombres(v.path("paymentItems"))).doesNotContain("Computador Q1", "Arriendo", "Gasto secreto");
    }

    @Test
    @DisplayName("ola 7.3 · lo que queda resta lo gastado por fuera del plan; el mercado ya gastado no se resta dos veces")
    void loQueQuedaRestaLoGastadoDeVerdad() throws Exception {
        String gasto = "{\"categoryId\":%d,\"amount\":%s,\"date\":\"%s\",\"description\":\"%s\"}";
        // Mercado: 250.000 de los 600.000 separados. Delivery (Salud aqui) 80.000 sin plan.
        assertThat(pedir(SAMY, "/v1/movements/save", String.format(gasto, mercado, "250000", "2026-11-03", "Exito")).path("correct").asBoolean()).isTrue();
        assertThat(pedir(SAMY, "/v1/movements/save", String.format(gasto, salud, "80000", "2026-11-04", "Drogueria")).path("correct").asBoolean()).isTrue();
        // Un ingreso suelto suma; lo de despues de hoy todavia no cuenta.
        pedir(SAMY, "/v1/movements/save", String.format(gasto, salario, "40000", "2026-11-02", "Venta"));
        pedir(SAMY, "/v1/movements/save", String.format(gasto, salud, "1000", "2026-11-10", "Futuro"));
        JsonNode v = pedir(SAMY, "/v1/plan/quincena", "{\"referenceDate\":\"" + HOY + "\"}").path("object").path("current");
        assertThat(num(v.path("otherSpending"))).isEqualByComparingTo("330000");
        assertThat(num(v.path("otherIncome"))).isEqualByComparingTo("40000");
        assertThat(num(v.path("provisionsLeft"))).as("600.000 - 250.000 ya gastados").isEqualByComparingTo("350000");
        // 2.800.000 + 40.000 - 190.000 - 350.000 - 330.000
        assertThat(num(v.path("leftover"))).isEqualByComparingTo("1970000");
        assertThat(v.path("otherSpendingItems").get(0).path("categoryName").asText()).isEqualTo("Mercado");
    }

    @Test
    @DisplayName("la quincena del 15 lleva la seguridad social del 25")
    void segundaQuincenaDeSamy() throws Exception {
        JsonNode v = pedir(SAMY, "/v1/plan/quincena", "{\"referenceDate\":\"" + HOY + "\"}")
                .path("object").path("next");
        assertThat(v.path("start").asText()).isEqualTo("2026-11-15");
        assertThat(v.path("end").asText()).isEqualTo("2026-11-30");
        assertThat(num(v.path("netIncome"))).isEqualByComparingTo("2800000");
        assertThat(num(v.path("payments"))).isEqualByComparingTo("510000");
        assertThat(num(v.path("leftover"))).isEqualByComparingTo("2290000");
    }

    @Test
    @DisplayName("las cuotas del computador: siete cada una, y se cuentan con el calendario")
    void cuotas() throws Exception {
        JsonNode c = pedir(SAMY, "/v1/plan/quincena", "{\"referenceDate\":\"" + HOY + "\"}")
                .path("object").path("installments");
        assertThat(c.size()).isEqualTo(2);
        c.forEach(i -> {
            assertThat(i.path("totalInstallments").asInt()).isEqualTo(7);
            /* Termina con la ultima cuota que falta (la de mayo de 2027). */
            assertThat(i.path("endDate").asText()).startsWith("2027-05");
        });
    }

    @Test
    @DisplayName("lo privado de Andy no aparece en el calendario ni en las responsabilidades de Samy")
    void privacidad() throws Exception {
        JsonNode cal = pedir(SAMY, "/v1/plan/calendar",
                "{\"from\":\"2026-11-01\",\"to\":\"2026-11-30\"}").path("object").path("items");
        assertThat(nombres(cal)).contains("Arriendo", "Gym").doesNotContain("Gasto secreto");

        JsonNode resp = pedir(SAMY, "/v1/plan/responsibilities",
                "{\"budgetStartDay\":1,\"referenceDate\":\"" + HOY + "\"}").path("object");
        String todo = resp.toString();
        assertThat(todo).doesNotContain("Gasto secreto").doesNotContain("999000");
        JsonNode andy = null;
        for (JsonNode p : resp.path("people")) if (p.path("userId").asLong() == ANDY) andy = p;
        assertThat(andy).isNotNull();
        assertThat(andy.path("name").asText()).isEqualTo("Andy");
        assertThat(num(andy.path("sharedTotal"))).as("solo el arriendo es compartido de Andy").isEqualByComparingTo("2300000");
    }

    @Test
    @DisplayName("una provision no se puede materializar como movimiento")
    void provisionNoGenera() throws Exception {
        JsonNode r = pedir(SAMY, "/v1/scheduled/materialize",
                "{\"occurrences\":[{\"scheduledMovementId\":" + provisionMercado
                        + ",\"periodStart\":\"2026-11-01\"}]}");
        assertThat(r.path("correct").asBoolean()).isFalse();
        assertThat(movimientos.findByScheduledMovementId(provisionMercado)).isEmpty();
    }

    @Test
    @DisplayName("una categoria privada no se le puede cargar a otra persona")
    void pagadorEnPrivada() throws Exception {
        JsonNode r = pedir(ANDY, "/v1/scheduled/save",
                "{\"name\":\"X\",\"categoryId\":" + personalAndy + ",\"amount\":1000,\"frequency\":\"MONTHLY\","
                        + "\"startDate\":\"2026-11-01\",\"dayOfMonth\":1,\"payerUserId\":" + SAMY + "}");
        assertThat(r.path("correct").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("un pendiente comun se puede pasar al otro; uno privado o ya confirmado, no")
    void cambiarQuienPagaUnPendiente() throws Exception {
        Long gym = programados.findAll().stream().filter(p -> p.getName().equals("Gym")).findFirst().get().getId();
        JsonNode r = pedir(SAMY, "/v1/scheduled/materialize",
                "{\"occurrences\":[{\"scheduledMovementId\":" + gym + ",\"periodStart\":\"2026-11-01\"}]}");
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        Long pendiente = movimientos.findByScheduledMovementId(gym).get(0).getId();
        assertThat(movimientos.findById(pendiente).get().getUserId()).isEqualTo(SAMY);

        JsonNode c = pedir(SAMY, "/v1/movements/reassign/" + pendiente, "{\"payerUserId\":" + ANDY + "}");
        assertThat(c.path("correct").asBoolean()).as(c.toString()).isTrue();
        assertThat(movimientos.findById(pendiente).get().getUserId())
                .as("este mes el gimnasio lo paga Andy: tiene que salir en SU lista")
                .isEqualTo(ANDY);

        Long secreto = programados.findAll().stream().filter(p -> p.getName().equals("Gasto secreto")).findFirst().get().getId();
        pedir(ANDY, "/v1/scheduled/materialize",
                "{\"occurrences\":[{\"scheduledMovementId\":" + secreto + ",\"periodStart\":\"2026-11-01\"}]}");
        Long privado = movimientos.findByScheduledMovementId(secreto).get(0).getId();
        assertThat(pedir(ANDY, "/v1/movements/reassign/" + privado, "{\"payerUserId\":" + SAMY + "}")
                .path("correct").asBoolean()).as("lo privado no se le carga al otro").isFalse();

        pedir(ANDY, "/v1/movements/confirm/" + pendiente, "{}");
        assertThat(pedir(ANDY, "/v1/movements/reassign/" + pendiente, "{\"payerUserId\":" + SAMY + "}")
                .path("correct").asBoolean()).as("lo confirmado ya lo pago alguien").isFalse();
    }

    @Test
    @DisplayName("copiar el presupuesto del mes anterior no pisa lo ya fijado y no duplica")
    void copiarDelAnterior() throws Exception {
        pedir(ANDY, "/v1/budget-allocation/save",
                "{\"categoryId\":" + mercado + ",\"amount\":1200000,\"budgetStartDay\":1,\"referenceDate\":\"2026-10-15\"}");
        pedir(ANDY, "/v1/budget-allocation/save",
                "{\"categoryId\":" + casa + ",\"amount\":3000000,\"budgetStartDay\":1,\"referenceDate\":\"2026-10-15\"}");
        pedir(ANDY, "/v1/budget-allocation/save",
                "{\"categoryId\":" + casa + ",\"amount\":3100000,\"budgetStartDay\":1,\"referenceDate\":\"2026-11-15\"}");

        JsonNode r = pedir(SAMY, "/v1/budget-allocation/copy-previous",
                "{\"budgetStartDay\":1,\"referenceDate\":\"2026-11-15\"}");
        assertThat(r.path("object").path("copied").asInt()).as("solo Mercado; Casa ya tenia").isEqualTo(1);
        assertThat(pedir(SAMY, "/v1/budget-allocation/copy-previous",
                "{\"budgetStartDay\":1,\"referenceDate\":\"2026-11-15\"}").path("object").path("copied").asInt())
                .isZero();

        java.math.BigDecimal noviembre = asignaciones.findAll().stream()
                .filter(a -> Boolean.TRUE.equals(a.getActive()) && java.time.LocalDate.of(2026, 11, 1).equals(a.getPeriodStart()))
                .map(a -> a.getAllocatedAmount()).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        /* Casa 3.100.000 (ya puesto) + Mercado 1.200.000 de octubre + los 600.000
           del mercado programado, que en octubre no existia (ola 7.8). */
        assertThat(noviembre).isEqualByComparingTo("4900000");
    }

    @Test
    @DisplayName("el presupuesto copiado sigue a los programados: lo que termino sale, lo nuevo entra, el margen queda")
    void copiarAjustaPorLosProgramados() throws Exception {
        // Noviembre: Deuda = computador (1.000.000) + Exito, que dura un mes (580.000).
        programar(SAMY, "Exito", deuda, "580000", 3, "PAYMENT", 1, null);
        // Diciembre: entra el aseo en Casa.
        pedir(ANDY, "/v1/scheduled/save", "{\"name\":\"Aseo\",\"categoryId\":" + casa
                + ",\"amount\":400000,\"frequency\":\"MONTHLY\",\"startDate\":\"2026-12-01\",\"dayOfMonth\":1}");
        // El celular de Samy se pago en noviembre y despues se borro el programado.
        Long celular = programados.findAll().stream().filter(p -> "Plan celular Samy".equals(p.getName()))
                .findFirst().orElseThrow().getId();
        movimientos.save(com.ohchurus.budget.entity.Movement.builder().userId(SAMY).categoryId(suscripcion)
                .amount(new BigDecimal("30000")).date(java.time.LocalDate.of(2026, 11, 1))
                .periodStart(java.time.LocalDate.of(2026, 11, 1)).scheduledMovementId(celular)
                .confirmed(true).active(true).build());
        programados.findById(celular).ifPresent(p -> { p.setActive(false); programados.save(p); });

        String nov = "\"budgetStartDay\":1,\"referenceDate\":\"2026-11-15\"";
        pedir(SAMY, "/v1/budget-allocation/save", "{\"categoryId\":" + deuda + ",\"amount\":1580000," + nov + "}");
        pedir(ANDY, "/v1/budget-allocation/save", "{\"categoryId\":" + casa + ",\"amount\":2500000," + nov + "}");
        pedir(ANDY, "/v1/budget-allocation/save", "{\"categoryId\":" + personalAndy + ",\"amount\":1050000," + nov + "}");
        pedir(SAMY, "/v1/budget-allocation/save", "{\"categoryId\":" + suscripcion + ",\"amount\":30000," + nov + "}");
        pedir(SAMY, "/v1/budget-allocation/save", "{\"categoryId\":" + mercado + ",\"amount\":1200000," + nov + "}");

        // Mercado de diciembre se borro a proposito: la copia automatica no lo repone.
        java.time.LocalDate dic = java.time.LocalDate.of(2026, 12, 1);
        asignaciones.save(com.ohchurus.budget.entity.BudgetAllocation.builder().userId(SAMY).categoryId(mercado)
                .householdId(categorias.findById(mercado).orElseThrow().getHouseholdId())
                .periodStart(dic).periodEnd(java.time.LocalDate.of(2026, 12, 31))
                .allocatedAmount(new BigDecimal("1200000")).active(false).build());

        JsonNode r = pedir(ANDY, "/v1/budget-allocation/copy-previous",
                "{\"budgetStartDay\":1,\"referenceDate\":\"2026-12-02\",\"automatic\":true}");
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();

        java.util.Map<Long, BigDecimal> diciembre = new java.util.HashMap<>();
        asignaciones.findAll().stream()
                .filter(a -> Boolean.TRUE.equals(a.getActive()) && dic.equals(a.getPeriodStart()))
                .forEach(a -> diciembre.put(a.getCategoryId(), a.getAllocatedAmount()));
        assertThat(diciembre.get(deuda)).as("sin el Exito").isEqualByComparingTo("1000000");
        assertThat(diciembre.get(casa)).as("arriendo + aseo + el margen de 200.000").isEqualByComparingTo("2900000");
        assertThat(diciembre.get(personalAndy)).as("sin programados: igual").isEqualByComparingTo("1050000");
        assertThat(diciembre).as("el celular se borro: no queda nada que presupuestar").doesNotContainKey(suscripcion);
        assertThat(diciembre).as("borrado a proposito este mes").doesNotContainKey(mercado);

        // A mano (el boton) si repone lo borrado.
        pedir(ANDY, "/v1/budget-allocation/copy-previous", "{\"budgetStartDay\":1,\"referenceDate\":\"2026-12-02\"}");
        assertThat(asignaciones.findAll().stream().anyMatch(a -> Boolean.TRUE.equals(a.getActive())
                && dic.equals(a.getPeriodStart()) && mercado.equals(a.getCategoryId()))).isTrue();
    }

    @Test
    @DisplayName("la cuota que se paga con lo apartado el mes anterior no baja lo libre otra vez")
    void unPagoConElAhorroNoBajaLoLibre() throws Exception {
        Long hogar = categorias.findById(deuda).orElseThrow().getHouseholdId();
        Long apartado = cat("Ahorro Samy", CategoryType.EXPENSE, hogar);
        programar(SAMY, "Aparta para el credito", apartado, "1000000", 15, "SAVING", null, null);
        String dic = "{\"budgetStartDay\":1,\"referenceDate\":\"2026-12-10\",\"scope\":\"PERSONA\",\"personUserId\":" + SAMY + "}";
        JsonNode antes = pedir(SAMY, "/v1/estado/periodo", dic).path("object").path("totals");

        String credito = "\"name\":\"Credito\",\"categoryId\":" + deuda + ",\"amount\":1000000,\"frequency\":\"MONTHLY\""
                + ",\"startDate\":\"2026-12-01\",\"dayOfMonth\":1,\"durationMonths\":15";
        JsonNode r = pedir(SAMY, "/v1/scheduled/save", "{" + credito + ",\"fundedFromCategoryId\":" + apartado + "}");
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        Long id = r.path("object").path("id").asLong();
        assertThat(r.path("object").path("fundedFromCategoryId").asLong()).isEqualTo(apartado);

        JsonNode despues = pedir(SAMY, "/v1/estado/periodo", dic).path("object").path("totals");
        assertThat(num(despues.path("toPay"))).as("no queda por pagar con lo del mes").isEqualByComparingTo(num(antes.path("toPay")));
        assertThat(num(despues.path("freeToSpend"))).as("lo libre no cambia").isEqualByComparingTo(num(antes.path("freeToSpend")));

        // El pendiente sin confirmar sigue al programado: quitar y volver a poner el ahorro.
        Long pendiente = movimientos.save(com.ohchurus.budget.entity.Movement.builder().userId(SAMY).categoryId(deuda)
                .amount(new BigDecimal("1000000")).date(java.time.LocalDate.of(2026, 12, 1))
                .periodStart(java.time.LocalDate.of(2026, 12, 1)).scheduledMovementId(id)
                .fundedFromCategoryId(apartado).confirmed(false).active(true).build()).getId();
        assertThat(pedir(SAMY, "/v1/scheduled/save", "{\"id\":" + id + "," + credito + ",\"fundedFromCategoryId\":0}")
                .path("correct").asBoolean()).isTrue();
        assertThat(movimientos.findById(pendiente).orElseThrow().getFundedFromCategoryId()).isNull();
        pedir(SAMY, "/v1/scheduled/save", "{\"id\":" + id + "," + credito + ",\"fundedFromCategoryId\":" + apartado + "}");
        assertThat(movimientos.findById(pendiente).orElseThrow().getFundedFromCategoryId()).isEqualTo(apartado);

        // Solo un pago, y no con su misma categoria.
        assertThat(pedir(SAMY, "/v1/scheduled/save", "{" + credito.replace("Credito", "Otro") + ",\"kind\":\"SAVING\",\"fundedFromCategoryId\":" + apartado + "}")
                .path("correct").asBoolean()).isFalse();
        assertThat(pedir(SAMY, "/v1/scheduled/save", "{" + credito.replace("Credito", "Otro") + ",\"fundedFromCategoryId\":" + deuda + "}")
                .path("correct").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("crear, cambiar o borrar un programado a mitad de mes mueve el presupuesto del periodo")
    void elPresupuestoSigueAlProgramado() throws Exception {
        java.time.LocalDate ini = com.ohchurus.budget.util.PeriodUtils.getStartOfPeriod(1, java.time.LocalDate.now());
        pedir(ANDY, "/v1/budget-allocation/save", "{\"categoryId\":" + casa
                + ",\"amount\":2500000,\"budgetStartDay\":1,\"referenceDate\":\"" + ini + "\"}");
        java.util.function.Supplier<BigDecimal> casaDelMes = () -> asignaciones
                .findByCategoryIdAndPeriodStartAndActiveTrue(casa, ini).orElseThrow().getAllocatedAmount();

        String aseo = "\"name\":\"Aseo\",\"categoryId\":" + casa + ",\"frequency\":\"MONTHLY\",\"startDate\":\""
                + ini + "\",\"dayOfMonth\":1,\"budgetStartDay\":1";
        JsonNode r = pedir(ANDY, "/v1/scheduled/save", "{" + aseo + ",\"amount\":400000}");
        Long id = r.path("object").path("id").asLong();
        assertThat(casaDelMes.get()).as("entra el aseo").isEqualByComparingTo("2900000");

        pedir(ANDY, "/v1/scheduled/save", "{\"id\":" + id + "," + aseo + ",\"amount\":300000}");
        assertThat(casaDelMes.get()).as("el aseo baja").isEqualByComparingTo("2800000");

        // Sin dia de corte no se sabe el periodo: no se toca nada.
        pedir(ANDY, "/v1/scheduled/delete/" + id, null);
        assertThat(casaDelMes.get()).isEqualByComparingTo("2800000");
        r = pedir(ANDY, "/v1/scheduled/save", "{" + aseo.replace("Aseo", "Aseo 2") + ",\"amount\":100000}");
        pedir(ANDY, "/v1/scheduled/delete/" + r.path("object").path("id").asLong() + "?budgetStartDay=1", null);
        assertThat(casaDelMes.get()).as("+100.000 al crear, -100.000 al borrar").isEqualByComparingTo("2800000");

        // Una categoria sin asignacion no gana una: el estado ya usa lo planeado.
        pedir(ANDY, "/v1/scheduled/save", "{" + aseo.replace(String.valueOf(casa), String.valueOf(salud)) + ",\"amount\":50000}");
        assertThat(asignaciones.findByCategoryIdAndPeriodStartAndActiveTrue(salud, ini)).isEmpty();
    }
}
