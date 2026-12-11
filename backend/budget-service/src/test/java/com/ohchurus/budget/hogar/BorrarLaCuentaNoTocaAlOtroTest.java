package com.ohchurus.budget.hogar;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ohchurus.budget.entity.BudgetAllocation;
import com.ohchurus.budget.entity.Card;
import com.ohchurus.budget.entity.CardPayment;
import com.ohchurus.budget.entity.Category;
import com.ohchurus.budget.entity.Household;
import com.ohchurus.budget.entity.HouseholdMember;
import com.ohchurus.budget.entity.Movement;
import com.ohchurus.budget.entity.ScheduledMovement;
import com.ohchurus.budget.enums.CategoryType;
import com.ohchurus.budget.enums.Frequency;
import com.ohchurus.budget.repository.BudgetAllocationRepository;
import com.ohchurus.budget.repository.CardPaymentRepository;
import com.ohchurus.budget.repository.CardRepository;
import com.ohchurus.budget.repository.CategoryRepository;
import com.ohchurus.budget.repository.HouseholdInvitationRepository;
import com.ohchurus.budget.repository.HouseholdMemberRepository;
import com.ohchurus.budget.repository.HouseholdRepository;
import com.ohchurus.budget.repository.MovementRepository;
import com.ohchurus.budget.repository.ProvisionMonthRepository;
import com.ohchurus.budget.repository.ScheduledMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * ============================================================================
 * BORRAR LA CUENTA NO TOCA AL OTRO
 * ============================================================================
 *
 * Ana borra su cuenta (Ley 1581, supresion; Apple y Google lo exigen). Lo suyo
 * se borra de verdad; lo del hogar se queda en el hogar, a cargo de Bruno; y
 * nada de Bruno cambia. Con la aplicacion entera levantada, por HTTP, con el
 * comprobante que firma auth-service.
 */
@SpringBootTest
@DisplayName("Borrar la cuenta: se borra lo propio, lo del hogar pasa al otro y lo del otro no se toca")
class BorrarLaCuentaNoTocaAlOtroTest {

    private static final Long ANA = 1L;
    private static final Long BRUNO = 2L;

    @Autowired private WebApplicationContext contexto;
    @Autowired private HouseholdRepository hogares;
    @Autowired private HouseholdMemberRepository miembros;
    @Autowired private HouseholdInvitationRepository invitaciones;
    @Autowired private CategoryRepository categorias;
    @Autowired private MovementRepository movimientos;
    @Autowired private ScheduledMovementRepository programados;
    @Autowired private BudgetAllocationRepository asignaciones;
    @Autowired private CardRepository tarjetas;
    @Autowired private CardPaymentRepository pagos;
    @Autowired private ProvisionMonthRepository bolsas;
    @Value("${secret}") private String secreto;

    private MockMvc mvc;
    private Long hogar;
    private Long privadaDeAna;
    private Long compartida;
    private Long gastoPrivadoDeAna;
    private Long gastoComunDeAna;
    private Long pendienteComunDeAna;
    private Long gastoDeBruno;
    private Long programadoPrivadoDeAna;
    private Long arriendoQuePagaAna;
    private Long tarjetaDeAna;
    private Long asignacionComunDeAna;

    @BeforeEach
    void prepararEscenario() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
        bolsas.deleteAll();
        pagos.deleteAll();
        tarjetas.deleteAll();
        invitaciones.deleteAll();
        movimientos.deleteAll();
        asignaciones.deleteAll();
        programados.deleteAll();
        categorias.deleteAll();
        miembros.deleteAll();
        hogares.deleteAll();

        hogar = hogares.save(Household.builder().name("Casa").active(true).build()).getId();
        miembros.save(HouseholdMember.builder().householdId(hogar).userId(ANA).role("OWNER").active(true).build());
        miembros.save(HouseholdMember.builder().householdId(hogar).userId(BRUNO).role("MEMBER").active(true).build());

        privadaDeAna = categoria(ANA, "Ropa de Ana", null);
        compartida = categoria(ANA, "Mercado", hogar);

        gastoPrivadoDeAna = movimiento(ANA, privadaDeAna, true, "Zapatos");
        gastoComunDeAna = movimiento(ANA, compartida, true, "Mercado de la semana");
        pendienteComunDeAna = movimiento(ANA, compartida, false, "Mercado por pagar");
        gastoDeBruno = movimiento(BRUNO, compartida, true, "Mercado de Bruno");

        programadoPrivadoDeAna = programado(ANA, privadaDeAna, null);
        arriendoQuePagaAna = programado(BRUNO, compartida, ANA);

        tarjetaDeAna = tarjetas.save(Card.builder().userId(ANA).householdId(hogar).name("Visa").active(true).build()).getId();
        pagos.save(CardPayment.builder().cardId(tarjetaDeAna).userId(ANA)
                .amount(new BigDecimal("100000")).paymentDate(LocalDate.now()).build());

        asignaciones.save(BudgetAllocation.builder().userId(ANA).categoryId(privadaDeAna)
                .periodStart(LocalDate.now().withDayOfMonth(1)).periodEnd(LocalDate.now().withDayOfMonth(28))
                .allocatedAmount(new BigDecimal("300000")).active(true).build());
        asignacionComunDeAna = asignaciones.save(BudgetAllocation.builder().userId(ANA).categoryId(compartida)
                .householdId(hogar)
                .periodStart(LocalDate.now().withDayOfMonth(1)).periodEnd(LocalDate.now().withDayOfMonth(28))
                .allocatedAmount(new BigDecimal("900000")).active(true).build()).getId();
    }

    private Long categoria(Long userId, String nombre, Long householdId) {
        return categorias.save(Category.builder().userId(userId).name(nombre).type(CategoryType.EXPENSE)
                .householdId(householdId).active(true).build()).getId();
    }

    private Long movimiento(Long userId, Long categoryId, boolean pagado, String nota) {
        return movimientos.save(Movement.builder().userId(userId).categoryId(categoryId).date(LocalDate.now())
                .amount(new BigDecimal("50000")).description(nota).confirmed(pagado).active(true).build()).getId();
    }

    private Long programado(Long userId, Long categoryId, Long quienPaga) {
        return programados.save(ScheduledMovement.builder().userId(userId).categoryId(categoryId).name("Programado")
                .amount(new BigDecimal("1000000")).frequency(Frequency.MONTHLY).startDate(LocalDate.now())
                .payerUserId(quienPaga).active(true).build()).getId();
    }

    private String comprobanteDe(Long userId, long validoPorMs) {
        return JWT.create().withIssuer("auth-service").withAudience("borrar-cuenta")
                .withClaim("userId", userId)
                .withExpiresAt(new Date(System.currentTimeMillis() + validoPorMs))
                .sign(Algorithm.HMAC256(secreto + "|borrar-cuenta"));
    }

    private String sesionDe(Long userId) {
        return "Bearer " + JWT.create().withSubject("u" + userId + "@ohchurus.com")
                .withClaim("userId", userId)
                .withExpiresAt(new Date(System.currentTimeMillis() + 3_600_000))
                .sign(Algorithm.HMAC256(secreto));
    }

    private String borrarComo(Long userId, String comprobante) throws Exception {
        return mvc.perform(post("/v1/account/erase").header("Authorization", sesionDe(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmacion\":\"" + comprobante + "\"}"))
                .andReturn().getResponse().getContentAsString();
    }

    @Nested
    @DisplayName("Ana comparte hogar con Bruno")
    class ConPareja {

        @Test
        @DisplayName("lo privado de Ana se borra de verdad")
        void loPrivadoSeBorra() throws Exception {
            assertThat(borrarComo(ANA, comprobanteDe(ANA, 60_000))).contains("\"correct\":true");

            assertThat(categorias.findById(privadaDeAna)).isEmpty();
            assertThat(movimientos.findById(gastoPrivadoDeAna)).isEmpty();
            assertThat(programados.findById(programadoPrivadoDeAna)).isEmpty();
            assertThat(tarjetas.findById(tarjetaDeAna)).isEmpty();
            assertThat(pagos.findAll()).isEmpty();
            assertThat(asignaciones.findAll()).extracting(BudgetAllocation::getId).containsExactly(asignacionComunDeAna);
        }

        @Test
        @DisplayName("lo del hogar pasa a Bruno, que queda de dueno; lo ya pagado se queda como historia")
        void loComunPasaABruno() throws Exception {
            borrarComo(ANA, comprobanteDe(ANA, 60_000));

            assertThat(categorias.findById(compartida)).get().extracting(Category::getUserId).isEqualTo(BRUNO);
            assertThat(movimientos.findById(pendienteComunDeAna)).get()
                    .as("lo que falta pagar del plan comun ahora lo paga Bruno")
                    .extracting(Movement::getUserId).isEqualTo(BRUNO);
            assertThat(movimientos.findById(gastoComunDeAna)).get()
                    .as("el gasto ya pagado sigue en el mes del hogar")
                    .extracting(Movement::getUserId).isEqualTo(ANA);
            assertThat(asignaciones.findById(asignacionComunDeAna)).get()
                    .extracting(BudgetAllocation::getUserId).isEqualTo(BRUNO);
            assertThat(programados.findById(arriendoQuePagaAna)).get()
                    .as("el arriendo que pagaba Ana vuelve a quien lo creo")
                    .extracting(ScheduledMovement::getPayerUserId).isNull();

            assertThat(miembros.findByHouseholdIdAndActiveTrue(hogar))
                    .extracting(HouseholdMember::getUserId).containsExactly(BRUNO);
            assertThat(miembros.findByHouseholdIdAndUserIdAndActiveTrue(hogar, BRUNO)).get()
                    .extracting(HouseholdMember::getRole).isEqualTo("OWNER");
            assertThat(hogares.findByIdAndActiveTrue(hogar)).isPresent();
        }

        @Test
        @DisplayName("nada de Bruno cambia")
        void nadaDeBrunoCambia() throws Exception {
            borrarComo(ANA, comprobanteDe(ANA, 60_000));

            Movement deBruno = movimientos.findById(gastoDeBruno).orElseThrow();
            assertThat(deBruno.getUserId()).isEqualTo(BRUNO);
            assertThat(deBruno.getDescription()).isEqualTo("Mercado de Bruno");
            assertThat(deBruno.getActive()).isTrue();
            assertThat(programados.findById(arriendoQuePagaAna)).get()
                    .extracting(ScheduledMovement::getUserId).isEqualTo(BRUNO);
        }

        @Test
        @DisplayName("si Bruno borra su cuenta, Ana se queda con el hogar y sus cosas intactas")
        void alReves() throws Exception {
            borrarComo(BRUNO, comprobanteDe(BRUNO, 60_000));

            assertThat(movimientos.findById(gastoDeBruno)).as("lo pagado por Bruno en el hogar se queda").isPresent();
            assertThat(movimientos.findById(gastoPrivadoDeAna)).isPresent();
            assertThat(categorias.findById(compartida)).get().extracting(Category::getUserId).isEqualTo(ANA);
            assertThat(miembros.findByHouseholdIdAndActiveTrue(hogar))
                    .extracting(HouseholdMember::getUserId).containsExactly(ANA);
        }
    }

    @Nested
    @DisplayName("Ana pago gastos comunes con su ahorro privado")
    class ConElAhorroPrivado {

        private Long ahorroDeAna;
        private Long comunPagadoConElAhorro;
        private Long pendienteDeBrunoConElAhorro;
        private Long programadoDeBrunoConElAhorro;

        @BeforeEach
        void conAhorro() {
            ahorroDeAna = categoria(ANA, "Ahorro de Ana", null);
            movimiento(ANA, ahorroDeAna, true, "Deposito");
            comunPagadoConElAhorro = movimientos.save(Movement.builder().userId(ANA).categoryId(compartida)
                    .date(LocalDate.now()).amount(new BigDecimal("50000")).description("Nevera")
                    .confirmed(true).active(true).fundedFromCategoryId(ahorroDeAna).build()).getId();
            /* Un pendiente que Ana le paso a Bruno ("esta vez lo pagas tu"), aun con su ahorro. */
            pendienteDeBrunoConElAhorro = movimientos.save(Movement.builder().userId(BRUNO).categoryId(compartida)
                    .date(LocalDate.now()).amount(new BigDecimal("50000")).description("Por pagar")
                    .confirmed(false).active(true).fundedFromCategoryId(ahorroDeAna).build()).getId();
            programadoDeBrunoConElAhorro = programados.save(ScheduledMovement.builder().userId(BRUNO)
                    .categoryId(compartida).name("Cuota").amount(new BigDecimal("50000")).frequency(Frequency.MONTHLY)
                    .startDate(LocalDate.now()).fundedFromCategoryId(ahorroDeAna).active(true).build()).getId();
        }

        private JsonNode hogarDeBruno() throws Exception {
            String r = mvc.perform(post("/v1/estado/periodo").header("Authorization", sesionDe(BRUNO))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"budgetStartDay\":1,\"referenceDate\":\"" + LocalDate.now() + "\"}"))
                    .andReturn().getResponse().getContentAsString();
            return new ObjectMapper().readTree(r).path("object").path("totals");
        }

        @Test
        @DisplayName("lo comun pagado con ese ahorro sigue contando como pagado con ahorro, no como gasto del sueldo")
        void elHistorialComunNoCambia() throws Exception {
            JsonNode antes = hogarDeBruno();
            assertThat(new BigDecimal(antes.path("fromSavings").asText())).isEqualByComparingTo("50000");

            assertThat(borrarComo(ANA, comprobanteDe(ANA, 60_000))).contains("\"correct\":true");

            JsonNode despues = hogarDeBruno();
            assertThat(new BigDecimal(despues.path("fromSavings").asText()))
                    .as("sigue pagado con ahorro").isEqualByComparingTo("50000");
            assertThat(new BigDecimal(despues.path("spent").asText()).subtract(new BigDecimal(despues.path("fromSavings").asText())))
                    .as("y lo que salio del sueldo no cambia")
                    .isEqualByComparingTo(new BigDecimal(antes.path("spent").asText()).subtract(new BigDecimal(antes.path("fromSavings").asText())));
            assertThat(movimientos.findById(comunPagadoConElAhorro)).get()
                    .extracting(Movement::getFundedFromCategoryId).isEqualTo(ahorroDeAna);
        }

        @Test
        @DisplayName("el ahorro queda archivado y sin su nombre; lo que faltaba pagar con el pasa a lo del mes")
        void elAhorroSeArchivaSinDatos() throws Exception {
            borrarComo(ANA, comprobanteDe(ANA, 60_000));

            Category archivada = categorias.findById(ahorroDeAna).orElseThrow();
            assertThat(archivada.getActive()).isFalse();
            assertThat(archivada.getName()).isEqualTo("Categoría archivada");
            assertThat(movimientos.findAll()).as("sus depositos se borran")
                    .noneMatch(m -> ahorroDeAna.equals(m.getCategoryId()));
            assertThat(movimientos.findById(pendienteDeBrunoConElAhorro)).get()
                    .extracting(Movement::getFundedFromCategoryId).isNull();
            assertThat(programados.findById(programadoDeBrunoConElAhorro)).get()
                    .extracting(ScheduledMovement::getFundedFromCategoryId).isNull();
        }

        @Test
        @DisplayName("Bruno puede seguir corrigiendo la nota de ese gasto comun")
        void elGastoConservadoSeEdita() throws Exception {
            borrarComo(ANA, comprobanteDe(ANA, 60_000));

            String r = mvc.perform(post("/v1/movements/save").header("Authorization", sesionDe(BRUNO))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"id\":" + comunPagadoConElAhorro + ",\"categoryId\":" + compartida
                                    + ",\"amount\":50000,\"date\":\"" + LocalDate.now()
                                    + "\",\"description\":\"Nevera nueva\",\"fundedFromCategoryId\":" + ahorroDeAna + "}"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(r).contains("\"correct\":true");
            Movement m = movimientos.findById(comunPagadoConElAhorro).orElseThrow();
            assertThat(m.getDescription()).isEqualTo("Nevera nueva");
            assertThat(m.getFundedFromCategoryId()).isEqualTo(ahorroDeAna);
        }
    }

    @Test
    @DisplayName("si Ana vive sola, el hogar se cierra y no queda nada suyo")
    void solaNoQuedaNada() throws Exception {
        miembros.findByHouseholdIdAndUserIdAndActiveTrue(hogar, BRUNO).ifPresent(miembros::delete);
        movimientos.deleteById(gastoDeBruno);
        programados.deleteById(arriendoQuePagaAna);

        assertThat(borrarComo(ANA, comprobanteDe(ANA, 60_000))).contains("\"correct\":true");

        assertThat(movimientos.findAll()).isEmpty();
        assertThat(categorias.findAll()).isEmpty();
        assertThat(asignaciones.findAll()).isEmpty();
        assertThat(miembros.findAll()).isEmpty();
        assertThat(hogares.findById(hogar)).get().satisfies(h -> {
            assertThat(h.getActive()).isFalse();
            assertThat(h.getName()).isEqualTo("Hogar cerrado");
        });
    }

    @Test
    @DisplayName("con un comprobante vencido no se borra nada")
    void comprobanteVencido() throws Exception {
        String r = borrarComo(ANA, comprobanteDe(ANA, -1_000));
        assertThat(r).contains("\"correct\":false").contains("\"errorCode\":403");
        assertThat(movimientos.findById(gastoPrivadoDeAna)).isPresent();
        assertThat(categorias.findById(privadaDeAna)).isPresent();
    }
}
