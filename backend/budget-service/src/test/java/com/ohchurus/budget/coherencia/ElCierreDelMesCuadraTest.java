package com.ohchurus.budget.coherencia;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ohchurus.budget.entity.BudgetAllocation;
import com.ohchurus.budget.entity.Category;
import com.ohchurus.budget.entity.Household;
import com.ohchurus.budget.entity.HouseholdMember;
import com.ohchurus.budget.entity.Movement;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * EL CIERRE DEL MES: lo que un presupuesto conjunto tiene que poder contestar
 * cuando el periodo termina.
 *
 *   · "Para mascotas esperabamos gastar 500.000 y gastamos 700.000."
 *   · "Esperabamos ahorrar 3.000.000 y no ahorramos nada."
 *   · "Lo de Delivery no estaba en el presupuesto."
 *   · Quien gasto que, cuanto le tocaba a cada uno y cuanto pago.
 *
 * Y que las cifras CUADREN entre si: la suma de las categorias es el total,
 * lo recibido mas lo pendiente es lo esperado, lo libre sale de la formula y
 * no de otra cuenta. Un hogar de dos con septiembre de 2026 ya cerrado, con
 * los casos que rompian las cifras metidos a proposito: un sub-gasto y un
 * gasto privado.
 */
@SpringBootTest
@DisplayName("El cierre del mes: presupuestado contra real, metas de ahorro y cifras que cuadran")
class ElCierreDelMesCuadraTest {

    private static final Long ANDY = 1L;
    private static final Long SAMY = 2L;
    private static final LocalDate SEP = LocalDate.of(2026, 9, 1);

    @Autowired private WebApplicationContext contexto;
    @Autowired private MovementRepository movimientos;
    @Autowired private CategoryRepository categorias;
    @Autowired private HouseholdRepository hogares;
    @Autowired private HouseholdMemberRepository miembros;
    @Autowired private BudgetAllocationRepository asignaciones;
    @Autowired private ScheduledMovementRepository programados;
    @Autowired private com.ohchurus.budget.repository.CardRepository tarjetas;
    @Value("${secret}") private String secreto;

    private final ObjectMapper json = new ObjectMapper();
    private MockMvc mvc;
    private Long hogar, salario, casa, mascotas, ahorro, delivery, personalAndy, personalSamy;
    private Long natilleraPendiente;
    private Long ahorroAndy;

    @BeforeEach
    void montar() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
        movimientos.deleteAll();
        asignaciones.deleteAll();
        programados.deleteAll();
        tarjetas.deleteAll();
        categorias.deleteAll();
        miembros.deleteAll();
        hogares.deleteAll();

        hogar = hogares.save(Household.builder().name("Familia").active(true).build()).getId();
        miembros.save(HouseholdMember.builder().householdId(hogar).userId(ANDY).role("OWNER")
                .displayName("Andy").active(true).build());
        miembros.save(HouseholdMember.builder().householdId(hogar).userId(SAMY).role("MEMBER")
                .displayName("Samy").active(true).build());

        salario = cat(ANDY, "Salario", CategoryType.INCOME, hogar);
        casa = cat(ANDY, "Casa", CategoryType.EXPENSE, hogar);
        mascotas = cat(ANDY, "Mascotas", CategoryType.EXPENSE, hogar);
        ahorro = cat(ANDY, "Ahorro", CategoryType.EXPENSE, hogar);
        delivery = cat(ANDY, "Delivery", CategoryType.EXPENSE, hogar);
        personalAndy = cat(ANDY, "Personal Andy", CategoryType.EXPENSE, null);
        personalSamy = cat(SAMY, "Personal Samy", CategoryType.EXPENSE, null);

        Long salAndy = programar(ANDY, "Salario Andy", salario, "7960000", 1, null);
        Long salSamy = programar(SAMY, "Salario Samy", salario, "6600000", 15, null);
        Long arriendo = programar(ANDY, "Arriendo", casa, "2300000", 1, "PAYMENT");
        Long natillera = programar(SAMY, "Natillera", casa, "315000", 1, "PAYMENT");
        ahorroAndy = programar(ANDY, "Ahorro Andy", ahorro, "3000000", 1, "SAVING");
        programar(SAMY, "Mascotas", mascotas, "500000", 1, "PROVISION");

        asignar(casa, hogar, ANDY, "2615000");
        asignar(mascotas, hogar, ANDY, "500000");
        asignar(ahorro, hogar, ANDY, "3000000");
        asignar(personalAndy, null, ANDY, "1000000");

        // Lo que paso en septiembre.
        mov(ANDY, salario, "7960000", SEP, true, salAndy);
        mov(SAMY, salario, "6600000", SEP.withDayOfMonth(15), true, salSamy);
        Long pagoArriendo = mov(ANDY, casa, "2300000", SEP, true, arriendo);
        natilleraPendiente = mov(SAMY, casa, "315000", SEP, false, natillera);
        // El ahorro de Andy NO se hizo: no hay movimiento.
        mov(SAMY, mascotas, "450000", SEP.withDayOfMonth(10), true, null);
        mov(ANDY, mascotas, "250000", SEP.withDayOfMonth(20), true, null);
        mov(ANDY, delivery, "80000", SEP.withDayOfMonth(12), true, null);
        mov(SAMY, personalSamy, "120000", SEP.withDayOfMonth(19), true, null);

        // Lo que NO es gasto ni ingreso y antes se colaba en las cifras.
        Movement hijo = base(ANDY, casa, "100000", SEP.withDayOfMonth(3), true, null);
        hijo.setParentMovementId(pagoArriendo);
        movimientos.save(hijo);
    }

    // ------------------------------------------------------------------------

    private Long cat(Long dueno, String nombre, CategoryType tipo, Long h) {
        return categorias.save(Category.builder().userId(dueno).name(nombre).type(tipo)
                .householdId(h).active(true).build()).getId();
    }

    private Long programar(Long quien, String nombre, Long categoria, String monto, int dia, String clase) throws Exception {
        String cuerpo = "{\"name\":\"" + nombre + "\",\"categoryId\":" + categoria + ",\"amount\":" + monto
                + ",\"frequency\":\"MONTHLY\",\"startDate\":\"2026-09-01\",\"dayOfMonth\":" + dia
                + (clase != null ? ",\"kind\":\"" + clase + "\"" : "") + "}";
        JsonNode r = pedir(quien, "/v1/scheduled/save", cuerpo);
        assertThat(r.path("correct").asBoolean()).as("no se pudo programar " + nombre + ": " + r).isTrue();
        return r.path("object").path("id").asLong();
    }

    private void asignar(Long categoria, Long h, Long quien, String monto) {
        asignaciones.save(BudgetAllocation.builder().userId(quien).categoryId(categoria).householdId(h)
                .periodStart(SEP).periodEnd(LocalDate.of(2026, 9, 30))
                .allocatedAmount(new BigDecimal(monto)).active(true).build());
    }

    private Movement base(Long quien, Long categoria, String monto, LocalDate fecha, boolean confirmado, Long programado) {
        return Movement.builder().userId(quien).categoryId(categoria).amount(new BigDecimal(monto))
                .date(fecha).description("m").confirmed(confirmado).active(true)
                .scheduledMovementId(programado).periodStart(programado != null ? SEP : null).build();
    }

    private Long mov(Long quien, Long categoria, String monto, LocalDate fecha, boolean confirmado, Long programado) {
        return movimientos.save(base(quien, categoria, monto, fecha, confirmado, programado)).getId();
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

    private JsonNode estado(Long quien, String alcance, Long persona) throws Exception {
        JsonNode r = pedir(quien, "/v1/estado/periodo", "{\"budgetStartDay\":1,\"referenceDate\":\"2026-09-10\""
                + (alcance != null ? ",\"scope\":\"" + alcance + "\"" : "")
                + (persona != null ? ",\"personUserId\":" + persona : "") + "}");
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        return r.path("object");
    }

    private static JsonNode categoria(JsonNode estado, Long id) {
        for (JsonNode c : estado.path("categories")) if (c.path("categoryId").asLong() == id) return c;
        return null;
    }

    private static BigDecimal num(JsonNode n) {
        return new BigDecimal(n.asText());
    }

    // ========================================================================

    @Test
    @DisplayName("mascotas: se esperaban 500.000 y se gastaron 700.000, y se sabe quien")
    void laBolsaDeMascotasSeExcedio() throws Exception {
        JsonNode m = categoria(estado(ANDY, null, null), mascotas);
        assertThat(num(m.path("allocated"))).isEqualByComparingTo("500000");
        assertThat(num(m.path("actual"))).isEqualByComparingTo("700000");
        assertThat(num(m.path("difference"))).as("se paso por 200.000").isEqualByComparingTo("-200000");
        assertThat(m.path("status").asText()).isEqualTo("EXCEDIDO");
        assertThat(num(m.path("provisionLeft"))).as("la bolsa se acabo").isEqualByComparingTo("0");
        assertThat(m.path("byPerson").toString()).contains("Samy").contains("Andy");
        for (JsonNode p : m.path("byPerson")) {
            BigDecimal esperado = "Samy".equals(p.path("name").asText()) ? new BigDecimal("450000") : new BigDecimal("250000");
            assertThat(num(p.path("actual"))).isEqualByComparingTo(esperado);
        }
    }

    @Test
    @DisplayName("ahorro: se esperaba ahorrar 3.000.000, no se ahorro nada, y el mes cerrado lo marca incumplido")
    void laMetaDeAhorroNoSeCumplio() throws Exception {
        JsonNode e = estado(ANDY, null, null);
        JsonNode a = categoria(e, ahorro);
        assertThat(a.path("kind").asText()).isEqualTo("SAVING");
        assertThat(num(a.path("actual"))).isEqualByComparingTo("0");
        assertThat(num(a.path("difference"))).as("faltaron 3.000.000 por ahorrar").isEqualByComparingTo("3000000");
        assertThat(a.path("status").asText()).isEqualTo("META_INCUMPLIDA");
        assertThat(num(e.path("totals").path("savingsGoal"))).isEqualByComparingTo("3000000");
        assertThat(num(e.path("totals").path("saved"))).isEqualByComparingTo("0");
        assertThat(e.path("compliance").path("savingsGoalsMissed").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("ahorrar lo planeado cumple la meta y NO cuenta como gasto")
    void ahorrarCumpleLaMeta() throws Exception {
        mov(ANDY, ahorro, "3000000", SEP.withDayOfMonth(2), true, null);
        JsonNode e = estado(ANDY, null, null);
        assertThat(categoria(e, ahorro).path("status").asText()).isEqualTo("META_CUMPLIDA");
        assertThat(num(e.path("totals").path("saved"))).isEqualByComparingTo("3000000");
        assertThat(num(e.path("totals").path("spent")))
                .as("el ahorro no es consumo: el gasto sigue siendo arriendo + mascotas + delivery")
                .isEqualByComparingTo("3080000");
        assertThat(e.path("totals").path("savingsRatePct").asDouble()).isEqualTo(20.6);
    }

    @Test
    @DisplayName("delivery no tenia presupuesto: sale como gasto sin presupuesto, no se esconde")
    void elGastoSinPresupuestoSeVe() throws Exception {
        JsonNode e = estado(ANDY, null, null);
        JsonNode d = categoria(e, delivery);
        assertThat(d).as("delivery tiene que salir aunque no tenga asignacion").isNotNull();
        assertThat(d.path("status").asText()).isEqualTo("SIN_PRESUPUESTO");
        assertThat(num(e.path("totals").path("unbudgetedSpending"))).isEqualByComparingTo("80000");
    }

    @Test
    @DisplayName("las cifras del hogar cuadran: categorias = total, recibido + pendiente = esperado")
    void lasCifrasDelHogarCuadran() throws Exception {
        JsonNode e = estado(ANDY, null, null);
        JsonNode t = e.path("totals");
        assertThat(num(t.path("incomeExpected"))).isEqualByComparingTo("14560000");
        assertThat(num(t.path("incomeReceived")).add(num(t.path("incomePending"))))
                .isEqualByComparingTo(num(t.path("incomeExpected")));
        assertThat(num(t.path("spent")))
                .as("arriendo + mascotas + delivery; sin el sub-gasto ni lo privado de Samy")
                .isEqualByComparingTo("3080000");

        BigDecimal gastos = BigDecimal.ZERO, asignado = BigDecimal.ZERO, comprometido = BigDecimal.ZERO;
        for (JsonNode c : e.path("categories")) {
            if (!"SAVING".equals(c.path("kind").asText())) gastos = gastos.add(num(c.path("actual")));
            asignado = asignado.add(num(c.path("allocated")));
            comprometido = comprometido.add(num(c.path("committed")));
            assertThat(num(c.path("available"))).as("disponible de " + c.path("categoryName").asText())
                    .isEqualByComparingTo(num(c.path("allocated")).subtract(num(c.path("actual"))).subtract(num(c.path("committed"))));
        }
        assertThat(gastos).as("la suma de las categorias es el total").isEqualByComparingTo(num(t.path("spent")));
        assertThat(asignado).isEqualByComparingTo(num(t.path("budgeted")));
        assertThat(comprometido).isEqualByComparingTo(num(t.path("committed")));
        assertThat(num(t.path("unassigned"))).isEqualByComparingTo(num(t.path("incomeExpected")).subtract(num(t.path("budgeted"))));
        assertThat(num(t.path("freeToSpend"))).as("libre sale de su formula").isEqualByComparingTo(
                num(t.path("incomeExpected")).subtract(num(t.path("spent"))).subtract(num(t.path("saved")))
                        .subtract(num(t.path("toPay"))).subtract(num(t.path("provisionsLeft"))));
        assertThat(num(t.path("toPay")))
                .as("falta la natillera y el ahorro que no se hizo, aunque el ahorro no tenga pendiente generado")
                .isEqualByComparingTo("3315000");

        JsonNode casaE = categoria(e, casa);
        assertThat(num(casaE.path("actual"))).isEqualByComparingTo("2300000");
        assertThat(num(casaE.path("committed"))).as("la natillera de Samy sigue por pagar").isEqualByComparingTo("315000");
        assertThat(casaE.path("status").asText()).isEqualTo("DENTRO");
        assertThat(categoria(e, personalSamy)).as("lo privado de Samy no sale en el hogar").isNull();
        assertThat(categoria(e, personalAndy)).as("lo personal no es del hogar").isNull();
    }

    @Test
    @DisplayName("cumplimiento: 3 compromisos, 1 pagado, 2 vencidos, 2 categorias pasadas")
    void elCumplimientoDelMes() throws Exception {
        JsonNode c = estado(ANDY, null, null).path("compliance");
        assertThat(c.path("billsTotal").asInt()).isEqualTo(3);
        assertThat(c.path("billsPaid").asInt()).isEqualTo(1);
        assertThat(c.path("billsOverdue").asInt()).isEqualTo(2);
        assertThat(c.path("categoriesOver").asInt()).as("mascotas y delivery").isEqualTo(2);
    }

    @Test
    @DisplayName("responsabilidades: cuanto le tocaba a cada uno, cuanto pago y cuanto le falta")
    void lasResponsabilidadesDeCadaUno() throws Exception {
        JsonNode e = estado(ANDY, null, null);
        BigDecimal suma = BigDecimal.ZERO;
        for (JsonNode r : e.path("responsibilities")) {
            suma = suma.add(num(r.path("total")));
            if (r.path("userId").asLong() == ANDY) {
                assertThat(num(r.path("bills"))).isEqualByComparingTo("2300000");
                assertThat(num(r.path("savings"))).isEqualByComparingTo("3000000");
                assertThat(num(r.path("paid"))).isEqualByComparingTo("2300000");
                assertThat(num(r.path("pending"))).as("le falta el ahorro").isEqualByComparingTo("3000000");
            } else {
                assertThat(num(r.path("bills"))).isEqualByComparingTo("315000");
                assertThat(num(r.path("provisions"))).isEqualByComparingTo("500000");
                assertThat(num(r.path("pending"))).isEqualByComparingTo("315000");
            }
        }
        assertThat(suma).as("Andy + Samy = todo lo planeado del hogar").isEqualByComparingTo("6115000");
        assertThat(suma).as("y es lo presupuestado del hogar").isEqualByComparingTo(num(e.path("totals").path("budgeted")));
    }

    @Test
    @DisplayName("el estado de Andy: sus ingresos, lo que le tocaba, lo que gasto y lo que le queda")
    void elEstadoDeUnaPersona() throws Exception {
        JsonNode e = estado(ANDY, "PERSONA", ANDY);
        JsonNode t = e.path("totals");
        assertThat(num(t.path("incomeReceived"))).isEqualByComparingTo("7960000");
        assertThat(num(t.path("budgeted"))).as("arriendo + ahorro + su presupuesto personal")
                .isEqualByComparingTo("6300000");
        assertThat(num(t.path("unassigned"))).isEqualByComparingTo("1660000");
        assertThat(num(t.path("spent"))).as("arriendo + su parte de mascotas + delivery").isEqualByComparingTo("2630000");
        assertThat(num(t.path("committed"))).as("la natillera es de Samy, no suya").isEqualByComparingTo("0");
        assertThat(num(t.path("freeToSpend")))
                .as("recibio 7.960.000, gasto 2.630.000 y le falta el ahorro de 3.000.000")
                .isEqualByComparingTo("2330000");
        assertThat(categoria(e, personalAndy)).isNotNull();
        assertThat(categoria(e, mascotas).path("status").asText())
                .as("la bolsa de mascotas es de Samy: lo que Andy gasto ahi esta fuera de lo suyo")
                .isEqualTo("SIN_PRESUPUESTO");
    }

    @Test
    @DisplayName("Andy mirando a Samy no ve lo privado de ella; Samy si")
    void lasPersonasSinFiltrarLoPrivado() throws Exception {
        JsonNode vista = estado(ANDY, "PERSONA", SAMY);
        assertThat(categoria(vista, personalSamy)).isNull();
        assertThat(num(vista.path("totals").path("spent"))).isEqualByComparingTo("450000");

        JsonNode propia = estado(SAMY, "PERSONA", SAMY);
        assertThat(categoria(propia, personalSamy)).isNotNull();
        assertThat(num(propia.path("totals").path("spent"))).isEqualByComparingTo("570000");
    }

    @Test
    @DisplayName("no se puede pedir el estado de alguien de fuera del hogar")
    void nadieDeFuera() throws Exception {
        JsonNode r = pedir(ANDY, "/v1/estado/periodo", "{\"budgetStartDay\":1,\"scope\":\"PERSONA\",\"personUserId\":99}");
        assertThat(r.path("correct").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("el historial pone septiembre contra octubre, categoria por categoria")
    void elHistorialMesAMes() throws Exception {
        JsonNode r = pedir(ANDY, "/v1/estado/historial",
                "{\"budgetStartDay\":1,\"referenceDate\":\"2026-10-10\",\"periods\":2}");
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        JsonNode p = r.path("object").path("periods");
        assertThat(p.size()).isEqualTo(2);
        assertThat(p.get(0).path("periodStart").asText()).isEqualTo("2026-09-01");
        assertThat(p.get(1).path("periodStart").asText()).isEqualTo("2026-10-01");
        JsonNode sepMascotas = null, octMascotas = null;
        for (JsonNode c : p.get(0).path("categories")) if (c.path("categoryId").asLong() == mascotas) sepMascotas = c;
        for (JsonNode c : p.get(1).path("categories")) if (c.path("categoryId").asLong() == mascotas) octMascotas = c;
        assertThat(sepMascotas.path("status").asText()).isEqualTo("EXCEDIDO");
        assertThat(num(sepMascotas.path("actual"))).isEqualByComparingTo("700000");
        assertThat(octMascotas).as("sin asignacion en octubre, lo presupuestado es la bolsa planeada").isNotNull();
        assertThat(num(octMascotas.path("allocated"))).isEqualByComparingTo("500000");
    }

    @Test
    @DisplayName("liberar parte del ahorro: el plan sigue en 3.000.000, se ahorra 1.000.000 y 2.000.000 pasan a lo libre")
    void liberarParteDelAhorro() throws Exception {
        Long pendiente = mov(ANDY, ahorro, "3000000", SEP, false, ahorroAndy);
        BigDecimal libreAntes = num(estado(ANDY, null, null).path("totals").path("freeToSpend"));

        JsonNode r = pedir(ANDY, "/v1/movements/release/" + pendiente, "{\"amount\":2000000}");
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        assertThat(num(r.path("object").path("stillPending"))).isEqualByComparingTo("1000000");
        pedir(ANDY, "/v1/movements/confirm/" + pendiente, "{}");

        JsonNode e = estado(ANDY, null, null);
        JsonNode a = categoria(e, ahorro);
        assertThat(num(a.path("allocated"))).as("liberar no cambia el presupuesto").isEqualByComparingTo("3000000");
        assertThat(num(a.path("actual"))).as("se ahorro de verdad 1.000.000").isEqualByComparingTo("1000000");
        assertThat(num(a.path("released"))).isEqualByComparingTo("2000000");
        assertThat(a.path("status").asText()).as("el mes cerro sin cumplir la meta").isEqualTo("META_INCUMPLIDA");
        assertThat(num(e.path("totals").path("released"))).isEqualByComparingTo("2000000");
        assertThat(num(e.path("totals").path("freeToSpend")))
                .as("lo libre sube exactamente lo liberado")
                .isEqualByComparingTo(libreAntes.add(new BigDecimal("2000000")));
        for (JsonNode p : e.path("responsibilities")) {
            if (p.path("userId").asLong() == ANDY) {
                assertThat(num(p.path("savings"))).as("lo que le tocaba sigue siendo 3.000.000").isEqualByComparingTo("3000000");
                assertThat(num(p.path("pending"))).as("ya no le falta nada: pago 1 y libero 2").isEqualByComparingTo("0");
            }
        }
    }

    @Test
    @DisplayName("liberar todo el ahorro: queda LIBERADO, no se regenera y el cierre dice que no se ahorro")
    void liberarTodoElAhorro() throws Exception {
        Long pendiente = mov(ANDY, ahorro, "3000000", SEP, false, ahorroAndy);
        assertThat(pedir(ANDY, "/v1/movements/release/" + pendiente, "{}").path("correct").asBoolean()).isTrue();
        pedir(ANDY, "/v1/scheduled/generate-pending", "{\"budgetStartDay\":1}");
        assertThat(movimientos.findAll().stream()
                .filter(m -> ahorroAndy.equals(m.getScheduledMovementId()) && SEP.equals(m.getPeriodStart())
                        && Boolean.TRUE.equals(m.getActive())).count())
                .as("la ocurrencia liberada no vuelve a aparecer por pagar").isZero();

        JsonNode a = categoria(estado(ANDY, null, null), ahorro);
        assertThat(num(a.path("allocated"))).isEqualByComparingTo("3000000");
        assertThat(num(a.path("actual"))).isEqualByComparingTo("0");
        assertThat(a.path("items").toString()).contains("LIBERADO");
        assertThat(a.path("status").asText()).isEqualTo("META_INCUMPLIDA");
    }

    @Test
    @DisplayName("no se libera lo ya pagado, ni mas de lo pendiente, ni lo de otro hogar")
    void liberarTieneLimites() throws Exception {
        Long pendiente = mov(ANDY, ahorro, "3000000", SEP, false, ahorroAndy);
        assertThat(pedir(ANDY, "/v1/movements/release/" + pendiente, "{\"amount\":5000000}").path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/movements/release/" + pendiente, "{\"amount\":0}").path("correct").asBoolean()).isFalse();
        assertThat(pedir(99L, "/v1/movements/release/" + pendiente, "{}").path("correct").asBoolean()).isFalse();
        pedir(ANDY, "/v1/movements/confirm/" + pendiente, "{}");
        assertThat(pedir(ANDY, "/v1/movements/release/" + pendiente, "{}").path("correct").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("deshacer una liberacion: el pago vuelve a estar por pagar por lo planeado, entero o en parte")
    void deshacerLiberacion() throws Exception {
        Long todo = mov(ANDY, ahorro, "3000000", SEP, false, ahorroAndy);
        BigDecimal libreAntes = num(estado(ANDY, null, null).path("totals").path("freeToSpend"));
        pedir(ANDY, "/v1/movements/release/" + todo, "{}");
        JsonNode r = pedir(ANDY, "/v1/movements/unrelease/" + todo, "{}");
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        Movement m = movimientos.findById(todo).orElseThrow();
        assertThat(m.getActive()).isTrue();
        assertThat(m.getAmount()).isEqualByComparingTo("3000000");
        assertThat(m.getReleasedAmount()).isNull();
        JsonNode e = estado(ANDY, null, null);
        assertThat(num(e.path("totals").path("freeToSpend"))).as("lo libre vuelve a lo de antes").isEqualByComparingTo(libreAntes);
        assertThat(num(categoria(e, ahorro).path("committed"))).isEqualByComparingTo("3000000");

        pedir(ANDY, "/v1/movements/release/" + todo, "{\"amount\":1000000}");
        pedir(ANDY, "/v1/movements/release/" + todo, "{\"amount\":500000}");
        assertThat(pedir(ANDY, "/v1/movements/unrelease/" + todo, "{}").path("correct").asBoolean()).isTrue();
        assertThat(movimientos.findById(todo).orElseThrow().getAmount()).as("las dos partes vuelven").isEqualByComparingTo("3000000");

        pedir(ANDY, "/v1/movements/release/" + todo, "{\"amount\":1000000}");
        pedir(ANDY, "/v1/movements/release/" + todo, "{}");
        assertThat(pedir(ANDY, "/v1/movements/unrelease/" + todo, "{}").path("correct").asBoolean()).isTrue();
        assertThat(movimientos.findById(todo).orElseThrow().getAmount()).as("parte y luego el resto: vuelve todo").isEqualByComparingTo("3000000");

        assertThat(pedir(ANDY, "/v1/movements/unrelease/" + todo, "{}").path("correct").asBoolean())
                .as("sin nada liberado no hay que deshacer").isFalse();
        pedir(ANDY, "/v1/movements/release/" + todo, "{}");
        assertThat(pedir(99L, "/v1/movements/unrelease/" + todo, "{}").path("correct").asBoolean())
                .as("alguien de otro hogar no lo toca").isFalse();
    }

    @Test
    @DisplayName("reparar el carro con el ahorro: es gasto de su categoria, lo libre no baja y el ahorro dice que se saco")
    void gastoPagadoConElAhorro() throws Exception {
        // Primero tiene que haber plata en el ahorro: no se paga con lo que no hay.
        mov(ANDY, ahorro, "1000000", SEP.withDayOfMonth(2), true, null);
        JsonNode antes = estado(ANDY, null, null);
        BigDecimal libreAntes = num(antes.path("totals").path("freeToSpend"));
        BigDecimal ahorradoAntes = num(antes.path("totals").path("saved"));
        JsonNode mascAntes = categoria(antes, mascotas);

        JsonNode r = pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + mascotas + ",\"amount\":800000,"
                + "\"date\":\"2026-09-22\",\"description\":\"Cirugia\",\"fundedFromCategoryId\":" + ahorro + "}");
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        Long id = r.path("object").path("id").asLong();
        assertThat(r.path("object").path("fundedFromCategoryId").asLong()).isEqualTo(ahorro);

        JsonNode e = estado(ANDY, null, null);
        JsonNode masc = categoria(e, mascotas);
        assertThat(num(masc.path("actual"))).as("si se gasto en mascotas")
                .isEqualByComparingTo(num(mascAntes.path("actual")).add(new BigDecimal("800000")));
        assertThat(num(masc.path("fromSavings"))).isEqualByComparingTo("800000");
        assertThat(masc.path("status").asText()).as("el presupuesto del mes se mide sin lo del ahorro")
                .isEqualTo(mascAntes.path("status").asText());
        assertThat(num(masc.path("provisionLeft"))).as("la bolsa no se gasto con la cirugia")
                .isEqualByComparingTo(num(mascAntes.path("provisionLeft")));
        JsonNode a = categoria(e, ahorro);
        assertThat(num(a.path("withdrawn"))).isEqualByComparingTo("800000");
        assertThat(a.path("withdrawals").toString()).contains("Cirugia").contains("Mascotas");
        assertThat(num(e.path("totals").path("fromSavings"))).isEqualByComparingTo("800000");
        assertThat(num(e.path("totals").path("netSaved"))).isEqualByComparingTo(ahorradoAntes.subtract(new BigDecimal("800000")));
        assertThat(num(e.path("totals").path("freeToSpend"))).as("no salio de lo del mes").isEqualByComparingTo(libreAntes);

        // Lo mismo se ve en lo de Andy.
        JsonNode suyo = estado(ANDY, "PERSONA", ANDY);
        assertThat(num(categoria(suyo, ahorro).path("withdrawn"))).isEqualByComparingTo("800000");

        // Editar sin decir nada lo deja; con 0 deja de salir del ahorro y lo libre baja.
        pedir(ANDY, "/v1/movements/save", "{\"id\":" + id + ",\"categoryId\":" + mascotas + ",\"amount\":800000,\"date\":\"2026-09-22\",\"description\":\"Cirugia de Milo\"}");
        assertThat(movimientos.findById(id).orElseThrow().getFundedFromCategoryId()).isEqualTo(ahorro);
        pedir(ANDY, "/v1/movements/save", "{\"id\":" + id + ",\"categoryId\":" + mascotas + ",\"amount\":800000,\"date\":\"2026-09-22\",\"fundedFromCategoryId\":0}");
        assertThat(movimientos.findById(id).orElseThrow().getFundedFromCategoryId()).isNull();
        assertThat(num(estado(ANDY, null, null).path("totals").path("freeToSpend")))
                .isEqualByComparingTo(libreAntes.subtract(new BigDecimal("800000")));
    }

    @Test
    @DisplayName("pagar con el ahorro tiene reglas: no del mismo ahorro, no de un ingreso, no de lo privado ajeno, solo gastos")
    void pagarConElAhorroTieneReglas() throws Exception {
        String gasto = "{\"categoryId\":%d,\"amount\":100000,\"date\":\"2026-09-22\",\"fundedFromCategoryId\":%d}";
        assertThat(pedir(ANDY, "/v1/movements/save", String.format(gasto, ahorro, ahorro)).path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/movements/save", String.format(gasto, delivery, salario)).path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/movements/save", String.format(gasto, delivery, personalSamy)).path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/movements/save", String.format(gasto, salario, ahorro)).path("correct").asBoolean()).isFalse();
        assertThat(pedir(99L, "/v1/movements/save", String.format(gasto, delivery, ahorro)).path("correct").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("una factura movida del 1 al dia de manana no sale vencida")
    void laFechaDelPendienteMandaSobreLaDelProgramado() throws Exception {
        LocalDate hoy = LocalDate.now();
        org.junit.jupiter.api.Assumptions.assumeTrue(hoy.getDayOfMonth() < hoy.lengthOfMonth());
        Long energia = programar(ANDY, "Energia", casa, "170000", 1, "PAYMENT");
        Movement m = base(ANDY, casa, "170000", hoy.plusDays(1), false, energia);
        m.setPeriodStart(hoy.withDayOfMonth(1));
        movimientos.save(m);
        JsonNode r = pedir(ANDY, "/v1/estado/periodo", "{\"budgetStartDay\":1,\"referenceDate\":\"" + hoy + "\"}");
        String items = categoria(r.path("object"), casa).path("items").toString();
        assertThat(items).contains("Energia");
        for (JsonNode it : categoria(r.path("object"), casa).path("items")) {
            if ("Energia".equals(it.path("name").asText())) {
                assertThat(it.path("status").asText()).isEqualTo("PENDIENTE");
                assertThat(it.path("date").asText()).isEqualTo(hoy.plusDays(1).toString());
            }
        }
    }

    @Test
    @DisplayName("el ahorro tiene saldo: lo que ya habia + lo que se mete - lo que se paga con el; no se reinicia cada mes")
    void elAhorroTieneSaldo() throws Exception {
        BigDecimal libreAntes = num(estado(ANDY, null, null).path("totals").path("freeToSpend"));
        // Lo que ya tenian ahorrado, cargado con fecha anterior al periodo: no toca este mes.
        JsonNode r = pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + ahorro
                + ",\"amount\":2000000,\"date\":\"2026-08-31\",\"description\":\"Lo que ya teniamos\"}");
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        JsonNode e = estado(ANDY, null, null);
        assertThat(num(categoria(e, ahorro).path("balance"))).isEqualByComparingTo("2000000");
        assertThat(num(e.path("totals").path("freeToSpend"))).as("lo de antes no sale de este mes").isEqualByComparingTo(libreAntes);

        // Meter este mes si sale de lo del mes.
        pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + ahorro + ",\"amount\":1000000,\"date\":\"2026-09-05\"}");
        // Pagar la reparacion con el ahorro: gasto de su categoria, baja el saldo, no lo libre.
        pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + mascotas + ",\"amount\":800000,\"date\":\"2026-09-06\","
                + "\"description\":\"Cirugia\",\"fundedFromCategoryId\":" + ahorro + "}");
        e = estado(ANDY, null, null);
        assertThat(num(categoria(e, ahorro).path("balance"))).isEqualByComparingTo("2200000");
        assertThat(num(e.path("totals").path("savingsBalance"))).isEqualByComparingTo("2200000");
        assertThat(num(e.path("totals").path("freeToSpend"))).as("solo baja lo que se metio este mes")
                .isEqualByComparingTo(libreAntes.subtract(new BigDecimal("1000000")));
        // Por persona: lo que metio y saco Andy; Samy no ha metido nada.
        assertThat(num(categoria(estado(ANDY, "PERSONA", ANDY), ahorro).path("balance"))).isEqualByComparingTo("2200000");
        JsonNode deSamy = categoria(estado(SAMY, "PERSONA", SAMY), ahorro);
        if (deSamy != null) assertThat(num(deSamy.path("balance"))).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("tarjeta: la compra cuenta el mes en que se hace; a cuotas, cada cuota en su mes; pagarla no vuelve a contar")
    void comprasConTarjeta() throws Exception {
        JsonNode t = pedir(ANDY, "/v1/cards/save", "{\"name\":\"NU\",\"paymentDay\":5}");
        assertThat(t.path("correct").asBoolean()).as(t.toString()).isTrue();
        Long nu = t.path("object").path("id").asLong();
        BigDecimal gastadoAntes = num(estado(ANDY, null, null).path("totals").path("spent"));
        BigDecimal libreAntes = num(estado(ANDY, null, null).path("totals").path("freeToSpend"));

        JsonNode una = pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + delivery + ",\"amount\":120000,"
                + "\"date\":\"2026-09-12\",\"cardId\":" + nu + "}");
        assertThat(una.path("correct").asBoolean()).as(una.toString()).isTrue();
        JsonNode nevera = pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + casa + ",\"amount\":1200001,"
                + "\"date\":\"2026-09-15\",\"description\":\"Nevera\",\"cardId\":" + nu + ",\"installments\":12}");
        assertThat(nevera.path("correct").asBoolean()).as(nevera.toString()).isTrue();
        Long compra = nevera.path("object").path("purchaseId").asLong();
        List<Movement> cuotas = movimientos.findByPurchaseIdAndActiveTrue(compra);
        assertThat(cuotas).hasSize(12);
        assertThat(cuotas.stream().map(Movement::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add))
                .as("las cuotas suman exactamente la compra").isEqualByComparingTo("1200001");
        assertThat(cuotas.stream().map(Movement::getDate).max(LocalDate::compareTo).orElseThrow())
                .isEqualTo(LocalDate.of(2027, 8, 15));

        JsonNode e = estado(ANDY, null, null);
        assertThat(num(e.path("totals").path("spent"))).as("120.000 + la primera cuota (100.001)")
                .isEqualByComparingTo(gastadoAntes.add(new BigDecimal("220001")));
        assertThat(num(e.path("totals").path("freeToSpend"))).isEqualByComparingTo(libreAntes.subtract(new BigDecimal("220001")));

        JsonNode d = pedir(ANDY, "/v1/debts/all", "{\"referenceDate\":\"2026-09-30\"}").path("object");
        JsonNode tarjeta = d.path("cards").get(0);
        assertThat(num(tarjeta.path("owed"))).isEqualByComparingTo("1320001");
        assertThat(num(tarjeta.path("dueNow"))).as("lo que ya se compro hasta el 30").isEqualByComparingTo("220001");
        assertThat(tarjeta.path("purchases").size()).isEqualTo(2);

        // Pagar la tarjeta: queda saldado lo de septiembre y no cambia lo gastado.
        JsonNode pago = pedir(ANDY, "/v1/cards/pay/" + nu, "{\"upTo\":\"2026-09-30\"}");
        assertThat(pago.path("object").path("paidItems").asInt()).isEqualTo(2);
        assertThat(num(pago.path("object").path("card").path("owed"))).isEqualByComparingTo("1100000");
        assertThat(num(estado(ANDY, null, null).path("totals").path("spent")))
                .isEqualByComparingTo(gastadoAntes.add(new BigDecimal("220001")));

        // Borrar una cuota borra la compra entera.
        pedir(ANDY, "/v1/movements/delete/" + cuotas.get(5).getId(), "{}");
        assertThat(movimientos.findByPurchaseIdAndActiveTrue(compra)).isEmpty();
        assertThat(pedir(ANDY, "/v1/cards/delete/" + nu, "{}").path("correct").asBoolean())
                .as("ya no debe nada: se puede borrar").isTrue();
    }

    @Test
    @DisplayName("tarjeta: solo la propia, no con el ahorro a la vez, solo gastos, y las cuotas no se cambian al editar")
    void laTarjetaTieneReglas() throws Exception {
        Long nu = pedir(ANDY, "/v1/cards/save", "{\"name\":\"NU\"}").path("object").path("id").asLong();
        String gasto = "{\"categoryId\":%d,\"amount\":100000,\"date\":\"2026-09-12\",\"cardId\":%d%s}";
        assertThat(pedir(SAMY, "/v1/movements/save", String.format(gasto, delivery, nu, "")).path("correct").asBoolean())
                .as("Samy no compra con la tarjeta de Andy").isFalse();
        assertThat(pedir(ANDY, "/v1/movements/save", String.format(gasto, delivery, nu, ",\"fundedFromCategoryId\":" + ahorro))
                .path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/movements/save", String.format(gasto, salario, nu, "")).path("correct").asBoolean()).isFalse();
        assertThat(pedir(SAMY, "/v1/cards/pay/" + nu, "{}").path("correct").asBoolean()).isFalse();
        assertThat(pedir(SAMY, "/v1/cards/delete/" + nu, "{}").path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/cards/save", "{\"name\":\"\"}").path("correct").asBoolean()).isFalse();

        JsonNode c = pedir(ANDY, "/v1/movements/save", String.format(gasto, delivery, nu, ",\"installments\":3"));
        Long id = c.path("object").path("id").asLong();
        assertThat(pedir(ANDY, "/v1/movements/save", "{\"id\":" + id + ",\"categoryId\":" + delivery
                + ",\"amount\":33334,\"date\":\"2026-09-12\",\"installments\":6}").path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/cards/delete/" + nu, "{}").path("correct").asBoolean())
                .as("con compras sin pagar no se borra").isFalse();
        // Samy ve la tarjeta de Andy en las deudas del hogar, pero no la puede usar.
        JsonNode d = pedir(SAMY, "/v1/debts/all", "{}").path("object");
        assertThat(d.path("cards").size()).isEqualTo(1);
        assertThat(d.path("cards").get(0).path("mine").asBoolean()).isFalse();
        assertThat(pedir(SAMY, "/v1/cards/mine", "{}").path("object").size()).isZero();
    }

    @Test
    @DisplayName("deuda en cuotas: se ve lo que falta y adelantar una cuota paga hoy la ultima")
    void deudaEnCuotasYAdelantar() throws Exception {
        JsonNode r = pedir(SAMY, "/v1/scheduled/save", "{\"name\":\"Credito\",\"categoryId\":" + casa
                + ",\"amount\":500000,\"frequency\":\"MONTHLY\",\"startDate\":\"2026-09-01\",\"durationMonths\":16,"
                + "\"dayOfMonth\":10,\"kind\":\"PAYMENT\"}");
        assertThat(r.path("correct").asBoolean()).as(r.toString()).isTrue();
        Long credito = r.path("object").path("id").asLong();
        JsonNode antes = deuda(SAMY, credito);
        assertThat(antes.path("totalInstallments").asInt()).isEqualTo(16);
        int faltaban = antes.path("remainingInstallments").asInt();

        JsonNode a = pedir(SAMY, "/v1/debts/advance/" + credito, "{}");
        assertThat(a.path("correct").asBoolean()).as(a.toString()).isTrue();
        JsonNode despues = deuda(SAMY, credito);
        assertThat(despues.path("remainingInstallments").asInt()).isEqualTo(faltaban - 1);
        assertThat(num(despues.path("remainingTotal"))).isEqualByComparingTo(num(antes.path("remainingTotal")).subtract(new BigDecimal("500000")));
        assertThat(despues.path("totalInstallments").asInt()).as("las cuotas son las mismas; una ya va pagada").isEqualTo(16);
        Movement pagada = movimientos.findById(a.path("object").path("movementId").asLong()).orElseThrow();
        assertThat(pagada.getDate()).isEqualTo(LocalDate.now());
        assertThat(pagada.getPeriodStart()).isEqualTo(LocalDate.of(2027, 12, 1));

        assertThat(pedir(99L, "/v1/debts/advance/" + credito, "{}").path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/debts/advance/" + ahorroAndy, "{}").path("correct").asBoolean())
                .as("sin fecha de fin no es una deuda en cuotas").isFalse();
    }

    @Test
    @DisplayName("QA 7.1 · con el ahorro se paga lo que hay: si no alcanza, no se anota")
    void noSeGastaElAhorroQueNoHay() throws Exception {
        mov(ANDY, ahorro, "500000", SEP.withDayOfMonth(2), true, null);
        JsonNode r = pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + mascotas + ",\"amount\":800000,"
                + "\"date\":\"2026-09-06\",\"fundedFromCategoryId\":" + ahorro + "}");
        assertThat(r.path("correct").asBoolean()).isFalse();
        assertThat(r.path("message").asText()).contains("500000").contains("800000");
        JsonNode ok = pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + mascotas + ",\"amount\":500000,"
                + "\"date\":\"2026-09-06\",\"fundedFromCategoryId\":" + ahorro + "}");
        assertThat(ok.path("correct").asBoolean()).as(ok.toString()).isTrue();
        // Editar el mismo gasto por el mismo valor no choca consigo mismo.
        Long id = ok.path("object").path("id").asLong();
        assertThat(pedir(ANDY, "/v1/movements/save", "{\"id\":" + id + ",\"categoryId\":" + mascotas + ",\"amount\":500000,"
                + "\"date\":\"2026-09-07\"}").path("correct").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("QA 7.1 · nadie mueve un gasto de la pareja a su categoria privada")
    void noSeRobaUnGastoAUnaCategoriaPrivada() throws Exception {
        Long deAndy = mov(ANDY, delivery, "45000", SEP.withDayOfMonth(8), true, null);
        JsonNode r = pedir(SAMY, "/v1/movements/save", "{\"id\":" + deAndy + ",\"categoryId\":" + personalSamy
                + ",\"amount\":45000,\"date\":\"2026-09-08\"}");
        assertThat(r.path("correct").asBoolean()).isFalse();
        assertThat(movimientos.findById(deAndy).orElseThrow().getCategoryId()).isEqualTo(delivery);
    }

    @Test
    @DisplayName("QA 7.1 · fechas y montos imposibles se rechazan con un mensaje claro")
    void fechasYMontosImposibles() throws Exception {
        String g = "{\"categoryId\":" + delivery + ",\"amount\":%s,\"date\":\"%s\"}";
        assertThat(pedir(ANDY, "/v1/movements/save", String.format(g, "1000", "0001-01-01")).path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/movements/save", String.format(g, "1000", "9999-12-31")).path("correct").asBoolean()).isFalse();
        JsonNode enorme = pedir(ANDY, "/v1/movements/save", String.format(g, "999999999999999", "2026-09-10"));
        assertThat(enorme.path("correct").asBoolean()).isFalse();
        assertThat(enorme.path("message").asText()).contains("demasiado grande");
    }

    @Test
    @DisplayName("QA 7.1 · un ingreso que no viene de un programado sale en la lista de ingresos")
    void elIngresoSueltoSeVeEnLaLista() throws Exception {
        pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + salario + ",\"amount\":200000,\"date\":\"2026-09-09\",\"description\":\"Venta bici\"}");
        JsonNode e = estado(ANDY, null, null);
        assertThat(e.path("incomeItems").toString()).contains("Venta bici");
        BigDecimal suma = BigDecimal.ZERO;
        for (JsonNode i : e.path("incomeItems")) suma = suma.add(num(i.path("amount")));
        assertThat(suma).as("la lista explica todo lo esperado").isEqualByComparingTo(num(e.path("totals").path("incomeExpected")));
    }

    @Test
    @DisplayName("QA 7.1 · tarjeta con corte: lo de antes del corte toca pagar, lo de despues va al siguiente")
    void elCicloDeLaTarjeta() throws Exception {
        java.time.LocalDate hoy = java.time.LocalDate.now();
        int diaCorte = hoy.getDayOfMonth() > 1 ? hoy.getDayOfMonth() - 1 : 1;
        Long nu = pedir(ANDY, "/v1/cards/save", "{\"name\":\"Nu\",\"cutoffDay\":" + diaCorte + ",\"paymentDay\":28}")
                .path("object").path("id").asLong();
        java.time.LocalDate corte = DeudasServiceCortes.ultimo(diaCorte, hoy);
        pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + delivery + ",\"amount\":30000,\"date\":\"" + corte + "\",\"cardId\":" + nu + "}");
        if (corte.isBefore(hoy)) {
            pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + delivery + ",\"amount\":20000,\"date\":\"" + hoy + "\",\"cardId\":" + nu + "}");
        }
        JsonNode t = pedir(ANDY, "/v1/cards/mine", "{}").path("object").get(0);
        assertThat(num(t.path("dueNow"))).isEqualByComparingTo("30000");
        assertThat(num(t.path("currentCycle"))).isEqualByComparingTo(corte.isBefore(hoy) ? "20000" : "0");
        assertThat(t.path("nextPaymentDate").asText()).endsWith("-28");
        // Pagar sin monto paga todo lo que se debe a hoy, extracto y ciclo.
        pedir(ANDY, "/v1/cards/pay/" + nu, "{}");
        assertThat(num(pedir(ANDY, "/v1/cards/mine", "{}").path("object").get(0).path("owed"))).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("ola 7.2 · la tarjeta se paga con el monto que se quiera, hasta lo que se debe a la fecha del pago")
    void pagoParcialDeLaTarjeta() throws Exception {
        Long nu = pedir(ANDY, "/v1/cards/save", "{\"name\":\"Nu\"}").path("object").path("id").asLong();
        String compra = "{\"categoryId\":" + delivery + ",\"amount\":%s,\"date\":\"%s\",\"cardId\":" + nu + "%s}";
        pedir(ANDY, "/v1/movements/save", String.format(compra, "100000", "2026-09-05", ""));
        pedir(ANDY, "/v1/movements/save", String.format(compra, "50000", "2026-09-20", ""));
        // 3 cuotas de 30.000: solo la de septiembre se debe al 30 de septiembre.
        pedir(ANDY, "/v1/movements/save", String.format(compra, "90000", "2026-09-25", ",\"installments\":3"));
        String al30 = "{\"upTo\":\"2026-09-30\",\"amount\":%s}";

        assertThat(pedir(ANDY, "/v1/cards/pay/" + nu, String.format(al30, "0")).path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/cards/pay/" + nu, String.format(al30, "-5")).path("correct").asBoolean()).isFalse();
        JsonNode demas = pedir(ANDY, "/v1/cards/pay/" + nu, String.format(al30, "180001"));
        assertThat(demas.path("correct").asBoolean()).as("al 30 de sep se deben 180.000, no mas").isFalse();
        assertThat(demas.path("message").asText()).contains("180000");
        assertThat(pedir(ANDY, "/v1/cards/pay/" + nu, "{\"upTo\":\"" + java.time.LocalDate.now().plusDays(3) + "\",\"amount\":1}")
                .path("correct").asBoolean()).as("fecha futura").isFalse();

        // Abono de 120.000: salda la de 100.000 y quedan 20.000 de abono.
        JsonNode p = pedir(ANDY, "/v1/cards/pay/" + nu, String.format(al30, "120000"));
        assertThat(p.path("correct").asBoolean()).as(p.toString()).isTrue();
        assertThat(p.path("object").path("paidItems").asInt()).isEqualTo(1);
        JsonNode t = p.path("object").path("card");
        assertThat(num(t.path("owed"))).as("240.000 - 120.000").isEqualByComparingTo("120000");
        assertThat(num(t.path("credit"))).isEqualByComparingTo("20000");
        assertThat(t.path("lastPaymentDate").asText()).isEqualTo("2026-09-30");
        assertThat(num(t.path("lastPaymentAmount"))).isEqualByComparingTo("120000");

        // El resto al 30: 60.000 (50.000 + 30.000 - 20.000 de abono). Sin monto paga todo eso.
        JsonNode resto = pedir(ANDY, "/v1/cards/pay/" + nu, "{\"upTo\":\"2026-09-30\"}");
        assertThat(num(resto.path("object").path("paidTotal"))).isEqualByComparingTo("60000");
        t = resto.path("object").path("card");
        assertThat(num(t.path("credit"))).isEqualByComparingTo("0");
        assertThat(num(t.path("owed"))).as("las 2 cuotas que faltan").isEqualByComparingTo("60000");
        assertThat(pedir(ANDY, "/v1/cards/pay/" + nu, String.format(al30, "1")).path("correct").asBoolean())
                .as("al 30 ya no se debe nada").isFalse();
    }

    @Test
    @DisplayName("ola 7.7 · el cupo: disponible = cupo - lo que se debe, solo lo ve el dueno, y se puede pasar")
    void elCupoDeLaTarjeta() throws Exception {
        JsonNode t = pedir(ANDY, "/v1/cards/save", "{\"name\":\"Nu\",\"creditLimit\":1000000}").path("object");
        Long nu = t.path("id").asLong();
        assertThat(num(t.path("creditLimit"))).isEqualByComparingTo("1000000");
        assertThat(num(t.path("available"))).as("sin compras, todo el cupo").isEqualByComparingTo("1000000");

        String compra = "{\"categoryId\":" + delivery + ",\"amount\":%s,\"date\":\"2026-09-10\",\"cardId\":" + nu + "%s}";
        pedir(ANDY, "/v1/movements/save", String.format(compra, "300000", ""));
        // A cuotas, el cupo se ocupa por todo lo que falta, no solo la cuota del mes.
        pedir(ANDY, "/v1/movements/save", String.format(compra, "200000", ",\"installments\":2"));
        t = pedir(ANDY, "/v1/cards/mine", "{}").path("object").get(0);
        assertThat(num(t.path("owed"))).isEqualByComparingTo("500000");
        assertThat(num(t.path("available"))).isEqualByComparingTo("500000");

        // Pagar libera cupo.
        pedir(ANDY, "/v1/cards/pay/" + nu, "{\"upTo\":\"2026-09-30\",\"amount\":300000}");
        t = pedir(ANDY, "/v1/cards/mine", "{}").path("object").get(0);
        assertThat(num(t.path("available"))).as("1.000.000 - 200.000 de las cuotas").isEqualByComparingTo("800000");

        // Pasarse del cupo no se impide (el banco manda): el disponible sale negativo.
        pedir(ANDY, "/v1/movements/save", String.format(compra, "900000", ""));
        t = pedir(ANDY, "/v1/cards/mine", "{}").path("object").get(0);
        assertThat(num(t.path("available"))).isEqualByComparingTo("-100000");

        // La pareja ve la tarjeta en las deudas del hogar, pero no su cupo ni su disponible.
        JsonNode deSamy = pedir(SAMY, "/v1/debts/all", "{}").path("object").path("cards").get(0);
        assertThat(deSamy.path("creditLimit").isNull()).isTrue();
        assertThat(deSamy.path("available").isNull()).isTrue();

        // El cupo debe ser mayor que cero; editar sin cupo lo quita.
        assertThat(pedir(ANDY, "/v1/cards/save", "{\"id\":" + nu + ",\"name\":\"Nu\",\"creditLimit\":0}")
                .path("correct").asBoolean()).isFalse();
        t = pedir(ANDY, "/v1/cards/save", "{\"id\":" + nu + ",\"name\":\"Nu\"}").path("object");
        assertThat(t.path("creditLimit").isNull()).isTrue();
        assertThat(t.path("available").isNull()).isTrue();
    }

    @Test
    @DisplayName("QA 7.1 · una deuda ya pagada no sigue en Deudas, y adelantar acerca el fin")
    void deudaPagadaYFinReal() throws Exception {
        JsonNode r = pedir(SAMY, "/v1/scheduled/save", "{\"name\":\"Celular\",\"categoryId\":" + casa
                + ",\"amount\":100000,\"frequency\":\"MONTHLY\",\"startDate\":\"" + java.time.LocalDate.now().withDayOfMonth(1)
                + "\",\"durationMonths\":2,\"dayOfMonth\":28,\"kind\":\"PAYMENT\"}");
        Long cel = r.path("object").path("id").asLong();
        String finAntes = deuda(SAMY, cel).path("endDate").asText();
        pedir(SAMY, "/v1/debts/advance/" + cel, "{}");
        assertThat(deuda(SAMY, cel).path("endDate").asText()).as("termina antes").isLessThan(finAntes);
        pedir(SAMY, "/v1/debts/advance/" + cel, "{}");
        for (JsonNode l : pedir(SAMY, "/v1/debts/all", "{}").path("object").path("loans")) {
            assertThat(l.path("scheduledMovementId").asLong()).as("pagada, ya no es deuda").isNotEqualTo(cel);
        }
    }

    @Test
    @DisplayName("QA 7.1 · no se crean dos categorias que solo cambian en mayusculas o tildes")
    void categoriasRepetidas() throws Exception {
        JsonNode r = pedir(SAMY, "/v1/categories/save", "{\"name\":\"  CASA \",\"type\":\"EXPENSE\",\"householdId\":" + hogar + "}");
        assertThat(r.path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/categories/save", "{\"name\":\"Delívery\",\"type\":\"EXPENSE\"}").path("correct").asBoolean()).isFalse();
        assertThat(pedir(ANDY, "/v1/categories/save", "{\"name\":\"Gimnasio\",\"type\":\"EXPENSE\"}").path("correct").asBoolean()).isTrue();
    }

    /** El ultimo dia de corte, igual que lo calcula el servicio. */
    private static final class DeudasServiceCortes {
        static java.time.LocalDate ultimo(int dia, java.time.LocalDate hoy) {
            java.time.LocalDate esteMes = hoy.withDayOfMonth(Math.min(dia, hoy.lengthOfMonth()));
            if (!esteMes.isAfter(hoy)) return esteMes;
            java.time.LocalDate anterior = hoy.minusMonths(1);
            return anterior.withDayOfMonth(Math.min(dia, anterior.lengthOfMonth()));
        }
    }

    private JsonNode deuda(Long quien, Long programado) throws Exception {
        for (JsonNode l : pedir(quien, "/v1/debts/all", "{}").path("object").path("loans")) {
            if (l.path("scheduledMovementId").asLong() == programado) return l;
        }
        throw new AssertionError("no aparece la deuda " + programado);
    }

    @Test
    @DisplayName("confirmar varios: todo o nada")
    void confirmarVariosEsTodoONada() throws Exception {
        Long otro = mov(ANDY, casa, "68000", SEP.withDayOfMonth(5), false, null);
        JsonNode mal = pedir(SAMY, "/v1/movements/confirm-batch",
                "{\"items\":[{\"id\":" + natilleraPendiente + "},{\"id\":999999}]}");
        assertThat(mal.path("correct").asBoolean()).isFalse();
        assertThat(movimientos.findById(natilleraPendiente).get().getConfirmed())
                .as("uno malo en la lista no deja confirmados los demas").isFalse();

        JsonNode bien = pedir(SAMY, "/v1/movements/confirm-batch",
                "{\"items\":[{\"id\":" + natilleraPendiente + ",\"amount\":320000},{\"id\":" + otro + "}]}");
        assertThat(bien.path("correct").asBoolean()).as(bien.toString()).isTrue();
        assertThat(bien.path("object").path("confirmed").asInt()).isEqualTo(2);
        assertThat(num(bien.path("object").path("total"))).isEqualByComparingTo("388000");
        assertThat(movimientos.findById(natilleraPendiente).get().getAmount()).isEqualByComparingTo("320000");
    }
}
