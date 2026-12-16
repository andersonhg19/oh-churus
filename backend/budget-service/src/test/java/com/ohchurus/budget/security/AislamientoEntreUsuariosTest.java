package com.ohchurus.budget.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.ohchurus.budget.entity.BudgetAllocation;
import com.ohchurus.budget.entity.Category;
import com.ohchurus.budget.entity.Household;
import com.ohchurus.budget.entity.HouseholdInvitation;
import com.ohchurus.budget.entity.HouseholdMember;
import com.ohchurus.budget.entity.Movement;
import com.ohchurus.budget.entity.ScheduledMovement;
import com.ohchurus.budget.enums.CategoryType;
import com.ohchurus.budget.enums.Frequency;
import com.ohchurus.budget.repository.BudgetAllocationRepository;
import com.ohchurus.budget.repository.CategoryRepository;
import com.ohchurus.budget.repository.HouseholdInvitationRepository;
import com.ohchurus.budget.repository.HouseholdMemberRepository;
import com.ohchurus.budget.repository.HouseholdRepository;
import com.ohchurus.budget.repository.MovementRepository;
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
import org.springframework.test.web.servlet.MvcResult;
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
 * MATRIZ DE AISLAMIENTO ENTRE USUARIOS
 * ============================================================================
 *
 * Este es el test que a este proyecto le faltaba.
 *
 * Habia 502 pruebas en verde y un 99-100% de cobertura, y ni una sola
 * comprobaba lo unico que de verdad importa en una app donde dos personas
 * guardan sus finanzas: que TU no puedas ver ni tocar lo MIO.
 *
 * No podia comprobarlo, ademas, por construccion: todas las pruebas eran
 * unitarias con mocks, y un mock nunca te dice que el filtro de seguridad no
 * esta cableado. Esta es la primera prueba del proyecto que levanta la
 * aplicacion entera —contexto de Spring, cadena de filtros, JPA sobre una base
 * de datos real en memoria— y ataca la API como lo haria una persona.
 *
 * COMO FUNCIONA
 * -------------
 * ANA (id 1) crea sus datos. BRUNO (id 2) se autentica con un token
 * perfectamente valido —es un usuario legitimo, no un intruso— e intenta
 * llegar a los datos de Ana por su id.
 *
 * QUE SE EXIGE
 * ------------
 * No se comprueba un codigo de estado concreto, sino las dos propiedades que
 * de verdad importan:
 *
 *   1. La respuesta NO contiene los datos de Ana.
 *   2. Despues del intento, los datos de Ana siguen intactos en la base.
 *
 * Asi el test sobrevive a que se decida devolver 403 o 404, y sigue midiendo
 * lo mismo.
 *
 * COMO SE USA
 * -----------
 * Si anades un endpoint que reciba un id, anadelo aqui. Si este test se pone
 * rojo, no lo ajustes: se acaba de abrir un agujero.
 */
@SpringBootTest
@DisplayName("Aislamiento entre usuarios: Bruno no puede llegar a los datos de Ana")
class AislamientoEntreUsuariosTest {

    private static final Long ANA = 1L;
    private static final Long BRUNO = 2L;

    @Autowired private WebApplicationContext contexto;
    @Autowired private MovementRepository movimientos;
    @Autowired private CategoryRepository categorias;
    @Autowired private ScheduledMovementRepository programados;
    @Autowired private BudgetAllocationRepository asignaciones;
    @Autowired private HouseholdRepository hogares;
    @Autowired private HouseholdMemberRepository miembros;
    @Autowired private HouseholdInvitationRepository invitaciones;

    @Value("${secret}") private String secreto;

    private MockMvc mvc;

    /* Datos de Ana */
    private Long categoriaDeAna;
    private Long movimientoDeAna;
    private Long programadoDeAna;
    private Long asignacionDeAna;
    private Long hogarDeAna;

    @BeforeEach
    void prepararEscenario() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();

        movimientos.deleteAll();
        asignaciones.deleteAll();
        programados.deleteAll();
        categorias.deleteAll();
        miembros.deleteAll();
        hogares.deleteAll();

        Household hogar = hogares.save(Household.builder().name("Casa de Ana").active(true).build());
        hogarDeAna = hogar.getId();
        miembros.save(HouseholdMember.builder()
                .householdId(hogarDeAna).userId(ANA).role("OWNER").active(true).build());

        Category cat = categorias.save(Category.builder()
                .userId(ANA).name("Arriendo de Ana").type(CategoryType.EXPENSE).active(true).build());
        categoriaDeAna = cat.getId();

        Movement mov = movimientos.save(Movement.builder()
                .userId(ANA).categoryId(categoriaDeAna).date(LocalDate.now())
                .amount(new BigDecimal("1500000")).description("Arriendo de Ana")
                .confirmed(true).active(true).build());
        movimientoDeAna = mov.getId();

        ScheduledMovement prog = programados.save(ScheduledMovement.builder()
                .userId(ANA).categoryId(categoriaDeAna).name("Arriendo mensual de Ana")
                .amount(new BigDecimal("1500000")).frequency(Frequency.MONTHLY)
                .startDate(LocalDate.now()).active(true).build());
        programadoDeAna = prog.getId();

        BudgetAllocation asig = asignaciones.save(BudgetAllocation.builder()
                .userId(ANA).categoryId(categoriaDeAna)
                .periodStart(LocalDate.now().withDayOfMonth(1))
                .periodEnd(LocalDate.now().withDayOfMonth(28))
                .allocatedAmount(new BigDecimal("2000000")).active(true).build());
        asignacionDeAna = asig.getId();
    }

    /** Token legitimo de Bruno: mismo formato y misma firma que el de verdad. */
    private String tokenDe(Long userId, String email) {
        return "Bearer " + JWT.create()
                .withSubject(email)
                .withClaim("userId", userId)
                .withClaim("name", email)
                .withExpiresAt(new Date(System.currentTimeMillis() + 3_600_000))
                .sign(Algorithm.HMAC256(secreto));
    }

    private String tokenDeBruno() { return tokenDe(BRUNO, "bruno@ohchurus.com"); }

    private String atacar(String ruta, String cuerpo) throws Exception {
        MvcResult r = mvc.perform(post(ruta)
                        .header("Authorization", tokenDeBruno())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo == null ? "{}" : cuerpo))
                .andReturn();
        return r.getResponse().getContentAsString();
    }

    /** La respuesta no puede llevar dentro nada de Ana. */
    private void noFiltraDatosDeAna(String respuesta, String pista) {
        assertThat(respuesta)
                .as("la respuesta filtro datos de Ana: " + respuesta)
                .doesNotContain(pista);
    }

    // ========================================================================
    @Nested
    @DisplayName("Lectura")
    class Lectura {

        @Test
        @DisplayName("no puede leer un movimiento de Ana por su id")
        void movimiento() throws Exception {
            noFiltraDatosDeAna(atacar("/v1/movements/get/" + movimientoDeAna, null),
                    "Arriendo de Ana");
        }

        @Test
        @DisplayName("no puede leer una categoria de Ana por su id")
        void categoria() throws Exception {
            noFiltraDatosDeAna(atacar("/v1/categories/get/" + categoriaDeAna, null),
                    "Arriendo de Ana");
        }

        @Test
        @DisplayName("no puede leer un programado de Ana por su id")
        void programado() throws Exception {
            noFiltraDatosDeAna(atacar("/v1/scheduled/get/" + programadoDeAna, null),
                    "Arriendo mensual de Ana");
        }

        @Test
        @DisplayName("no puede listar los sub-movimientos de un movimiento de Ana")
        void hijos() throws Exception {
            movimientos.save(Movement.builder()
                    .userId(ANA).categoryId(categoriaDeAna).date(LocalDate.now())
                    .amount(new BigDecimal("500000")).description("Detalle privado de Ana")
                    .parentMovementId(movimientoDeAna).confirmed(true).active(true)
                    .build());
            noFiltraDatosDeAna(atacar("/v1/movements/children/" + movimientoDeAna, null),
                    "Detalle privado de Ana");
        }
    }

    // ========================================================================
    @Nested
    @DisplayName("Escritura")
    class Escritura {

        @Test
        @DisplayName("no puede borrar un movimiento de Ana")
        void borrarMovimiento() throws Exception {
            atacar("/v1/movements/delete/" + movimientoDeAna, null);
            assertThat(movimientos.findById(movimientoDeAna))
                    .as("el movimiento de Ana tenia que seguir activo")
                    .get().extracting(Movement::getActive).isEqualTo(true);
        }

        @Test
        @DisplayName("no puede borrar una categoria de Ana")
        void borrarCategoria() throws Exception {
            atacar("/v1/categories/delete/" + categoriaDeAna, null);
            assertThat(categorias.findById(categoriaDeAna))
                    .get().extracting(Category::getActive).isEqualTo(true);
        }

        @Test
        @DisplayName("no puede borrar un programado de Ana")
        void borrarProgramado() throws Exception {
            atacar("/v1/scheduled/delete/" + programadoDeAna, null);
            assertThat(programados.findById(programadoDeAna))
                    .get().extracting(ScheduledMovement::getActive).isEqualTo(true);
        }

        @Test
        @DisplayName("no puede materializar una ocurrencia de un programado de Ana")
        void materializarOcurrenciaAjena() throws Exception {
            /* "Materializar" crea un movimiento a nombre del DUENO del
               programado. Sin control de acceso, Bruno podria escribir gastos
               en la contabilidad de Ana con solo saber el id de su programado
               y una fecha, y ella los veria aparecer sin haberlos pedido. */
            long antes = movimientos.findAll().stream()
                    .filter(m -> programadoDeAna.equals(m.getScheduledMovementId())).count();

            atacar("/v1/scheduled/materialize",
                    "{\"occurrences\":[{\"scheduledMovementId\":" + programadoDeAna
                            + ",\"periodStart\":\"" + LocalDate.now().withDayOfMonth(1) + "\"}]}");

            assertThat(movimientos.findAll().stream()
                    .filter(m -> programadoDeAna.equals(m.getScheduledMovementId())).count())
                    .as("Bruno le escribio un movimiento a Ana en su propia contabilidad")
                    .isEqualTo(antes);
        }

        @Test
        @DisplayName("no puede borrar una asignacion de presupuesto de Ana")
        void borrarAsignacion() throws Exception {
            atacar("/v1/budget-allocation/delete/" + asignacionDeAna, null);
            assertThat(asignaciones.findById(asignacionDeAna))
                    .get().extracting(BudgetAllocation::getActive).isEqualTo(true);
        }

        @Test
        @DisplayName("no puede reescribir el importe de un movimiento de Ana al confirmarlo")
        void confirmarConOtroImporte() throws Exception {
            atacar("/v1/movements/confirm/" + movimientoDeAna, "{\"amount\":9999999}");
            assertThat(movimientos.findById(movimientoDeAna))
                    .as("le cambiaron el importe a Ana: su presupuesto queda corrupto")
                    .get().extracting(Movement::getAmount)
                    .isEqualTo(new BigDecimal("1500000.00"));
        }

        @Test
        @DisplayName("no puede deshacer la liberacion de un pendiente de Ana")
        void deshacerLiberacionAjena() throws Exception {
            Movement m = movimientos.findById(movimientoDeAna).orElseThrow();
            m.setReleasedAmount(new BigDecimal("100000.00"));
            movimientos.save(m);
            atacar("/v1/movements/unrelease/" + movimientoDeAna, "{}");
            assertThat(movimientos.findById(movimientoDeAna))
                    .as("Bruno le deshizo la liberacion a Ana")
                    .get().extracting(Movement::getReleasedAmount)
                    .isNotNull();
        }

        @Test
        @DisplayName("no puede liberar la plata de un pendiente de Ana")
        void liberarAjeno() throws Exception {
            atacar("/v1/movements/release/" + movimientoDeAna, "{\"amount\":100000}");
            assertThat(movimientos.findById(movimientoDeAna))
                    .as("Bruno le libero plata a Ana")
                    .get().extracting(Movement::getReleasedAmount)
                    .isNull();
        }

        @Test
        @DisplayName("no puede confirmar en lote un movimiento de Ana ni cambiarle el importe")
        void confirmarEnLote() throws Exception {
            atacar("/v1/movements/confirm-batch", "{\"items\":[{\"id\":" + movimientoDeAna + ",\"amount\":9999999}]}");
            assertThat(movimientos.findById(movimientoDeAna))
                    .as("el lote le cambio el importe a Ana")
                    .get().extracting(Movement::getAmount)
                    .isEqualTo(new BigDecimal("1500000.00"));
        }

        @Test
        @DisplayName("no puede pasarle a su nombre (ni a nadie) un pendiente de Ana")
        void reasignarPagadorAjeno() throws Exception {
            atacar("/v1/movements/reassign/" + movimientoDeAna, "{\"payerUserId\":" + BRUNO + "}");
            assertThat(movimientos.findById(movimientoDeAna))
                    .as("Bruno se quedo con un movimiento de Ana cambiando quien lo paga")
                    .get().extracting(Movement::getUserId).isEqualTo(ANA);
        }

        @Test
        @DisplayName("no puede robarse un movimiento de Ana mandando su id en save")
        void reasignarMovimiento() throws Exception {
            atacar("/v1/movements/save",
                    "{\"id\":" + movimientoDeAna + ",\"userId\":" + BRUNO
                            + ",\"categoryId\":" + categoriaDeAna
                            + ",\"date\":\"" + LocalDate.now() + "\",\"amount\":1,"
                            + "\"description\":\"mio ahora\"}");
            assertThat(movimientos.findById(movimientoDeAna))
                    .as("el movimiento cambio de dueno")
                    .get().extracting(Movement::getUserId).isEqualTo(ANA);
        }
    }

    // ========================================================================
    @Nested
    @DisplayName("Creacion: no se puede plantar nada dentro de la cuenta de otro")
    class Creacion {

        /* El ultimo hueco, y el mas silencioso: las lecturas y los borrados ya
           estaban cerrados, pero CREAR seguia tomando el dueno del cuerpo. Se
           demostro con trafico real contra el stack: Ana enviaba
           {"userId": <id de Bruno>} con su propio token y la categoria
           aparecia en el arbol de Bruno. No es solo un dato ajeno: es meterle
           a otro algo que no puso, y que ademas cuenta en sus cifras. */

        @Test
        @DisplayName("no puede crear una categoria a nombre de Ana")
        void categoria() throws Exception {
            atacar("/v1/categories/save",
                    "{\"userId\":" + ANA + ",\"name\":\"Plantada por Bruno\",\"type\":\"EXPENSE\"}");
            assertThat(categorias.findAll())
                    .as("aparecio una categoria a nombre de Ana que Ana no creo")
                    .noneMatch(c -> ANA.equals(c.getUserId())
                            && "Plantada por Bruno".equals(c.getName()));
        }

        @Test
        @DisplayName("no puede crear un movimiento a nombre de Ana")
        void movimiento() throws Exception {
            atacar("/v1/movements/save",
                    "{\"userId\":" + ANA + ",\"categoryId\":" + categoriaDeAna
                            + ",\"date\":\"" + LocalDate.now() + "\",\"amount\":1000,"
                            + "\"description\":\"Plantado por Bruno\"}");
            assertThat(movimientos.findAll())
                    .as("le aparecio a Ana un gasto que no hizo, y le descuadra el mes")
                    .noneMatch(m -> ANA.equals(m.getUserId())
                            && "Plantado por Bruno".equals(m.getDescription()));
        }

        @Test
        @DisplayName("no puede crear un programado a nombre de Ana")
        void programado() throws Exception {
            atacar("/v1/scheduled/save",
                    "{\"userId\":" + ANA + ",\"categoryId\":" + categoriaDeAna
                            + ",\"name\":\"Plantado por Bruno\",\"amount\":1000,"
                            + "\"frequency\":\"MONTHLY\",\"startDate\":\"" + LocalDate.now() + "\"}");
            assertThat(programados.findAll())
                    .noneMatch(p -> ANA.equals(p.getUserId())
                            && "Plantado por Bruno".equals(p.getName()));
        }

        @Test
        @DisplayName("no puede presupuestar sobre una categoria de Ana")
        void asignacion() throws Exception {
            /* Ana ya tiene 2.000.000 presupuestados en esta categoria. Como el
               guardado es un upsert por (categoria, periodo), el ataque no
               crearia una fila nueva: le REESCRIBIRIA la suya. Por eso se
               comprueba el importe y no el numero de filas. */
            atacar("/v1/budget-allocation/save",
                    "{\"categoryId\":" + categoriaDeAna + ",\"amount\":500000,\"budgetStartDay\":1}");
            assertThat(asignaciones.findById(asignacionDeAna))
                    .as("le reescribieron a Ana su presupuesto del mes")
                    .get().extracting(BudgetAllocation::getAllocatedAmount)
                    .isEqualTo(new BigDecimal("2000000.00"));
            assertThat(asignaciones.findAll())
                    .as("ademas le aparecio una asignacion nueva que no puso")
                    .hasSize(1);
        }
    }

    // ========================================================================
    @Nested
    @DisplayName("Tarjetas y deudas")
    class TarjetasYDeudas {

        @Autowired private com.ohchurus.budget.repository.CardRepository tarjetas;

        private Long tarjetaDeAna() {
            return tarjetas.save(com.ohchurus.budget.entity.Card.builder()
                    .userId(ANA).householdId(hogarDeAna).name("Visa de Ana").active(true).build()).getId();
        }

        @Test
        @DisplayName("no puede ver la tarjeta de Ana ni lo que debe en ella")
        void verTarjetaAjena() throws Exception {
            tarjetaDeAna();
            noFiltraDatosDeAna(atacar("/v1/cards/mine", "{}"), "Visa de Ana");
            noFiltraDatosDeAna(atacar("/v1/debts/all", "{}"), "Visa de Ana");
        }

        @Autowired private com.ohchurus.budget.repository.CardPaymentRepository pagosDeTarjeta;

        @Test
        @DisplayName("no puede ver los pagos que Ana le hizo a su tarjeta")
        void verPagosDeTarjetaAjenos() throws Exception {
            Long visa = tarjetaDeAna();
            pagosDeTarjeta.save(com.ohchurus.budget.entity.CardPayment.builder().cardId(visa).userId(ANA)
                    .amount(new BigDecimal("987654")).paymentDate(LocalDate.now()).build());
            String r = atacar("/v1/cards/payments", "{}");
            noFiltraDatosDeAna(r, "Visa de Ana");
            noFiltraDatosDeAna(r, "987654");
        }

        @Test
        @DisplayName("no puede pagar, renombrar ni borrar la tarjeta de Ana")
        void tocarTarjetaAjena() throws Exception {
            Long visa = tarjetaDeAna();
            atacar("/v1/cards/pay/" + visa, "{}");
            atacar("/v1/cards/save", "{\"id\":" + visa + ",\"name\":\"Robada\"}");
            atacar("/v1/cards/delete/" + visa, null);
            com.ohchurus.budget.entity.Card t = tarjetas.findById(visa).orElseThrow();
            assertThat(t.getName()).isEqualTo("Visa de Ana");
            assertThat(t.getActive()).isTrue();
        }

        @Test
        @DisplayName("no puede adelantar una cuota de una deuda de Ana")
        void adelantarCuotaAjena() throws Exception {
            ScheduledMovement credito = programados.save(ScheduledMovement.builder()
                    .userId(ANA).categoryId(categoriaDeAna).name("Credito de Ana")
                    .amount(new BigDecimal("700000")).frequency(Frequency.MONTHLY)
                    .startDate(LocalDate.now()).endDate(LocalDate.now().plusMonths(6)).active(true).build());
            long antes = movimientos.count();
            atacar("/v1/debts/advance/" + credito.getId(), "{}");
            assertThat(movimientos.count()).as("no se creo ningun pago a nombre de Ana").isEqualTo(antes);
        }
    }

    @Nested
    @DisplayName("Plata por separar de un mes (ola 7.13)")
    class BolsasDelMes {

        @Autowired private com.ohchurus.budget.repository.ProvisionMonthRepository bolsasDelMes;

        @Test
        @DisplayName("no puede cambiarle ni deshacerle a Ana el valor del mes de su plata por separar")
        void ajustarBolsaAjena() throws Exception {
            bolsasDelMes.deleteAll();
            ScheduledMovement mercado = programados.save(ScheduledMovement.builder()
                    .userId(ANA).categoryId(categoriaDeAna).name("Mercado de Ana")
                    .amount(new BigDecimal("600000")).frequency(Frequency.MONTHLY).kind(com.ohchurus.budget.enums.ScheduledKind.PROVISION)
                    .startDate(LocalDate.now().withDayOfMonth(1)).dayOfMonth(1).active(true).build());
            String mes = LocalDate.now().withDayOfMonth(1).toString();
            String cuerpo = "{\"scheduledMovementId\":" + mercado.getId() + ",\"periodKey\":\"" + mes + "\",\"amount\":0}";
            atacar("/v1/scheduled/provision-month/set", cuerpo);
            assertThat(bolsasDelMes.findByScheduledMovementId(mercado.getId()))
                    .as("Bruno le cambio a Ana su plata por separar").isEmpty();

            bolsasDelMes.save(com.ohchurus.budget.entity.ProvisionMonth.builder().scheduledMovementId(mercado.getId())
                    .periodKey(LocalDate.now().withDayOfMonth(1)).amount(new BigDecimal("900000"))
                    .categoryId(categoriaDeAna).userId(ANA).build());
            atacar("/v1/scheduled/provision-month/undo", cuerpo);
            assertThat(bolsasDelMes.findByScheduledMovementId(mercado.getId()))
                    .as("Bruno le deshizo a Ana su ajuste").hasSize(1);
            bolsasDelMes.deleteAll();
        }
    }

    @Nested
    @DisplayName("Nucleo familiar")
    class NucleoFamiliar {

        @Test
        @DisplayName("no puede meterse solo en el hogar de Ana (add-member ya no existe; invite exige ser el dueno)")
        void autoinvitarse() throws Exception {
            atacar("/v1/household/add-member",
                    "{\"householdId\":" + hogarDeAna + ",\"userId\":" + BRUNO + "}");
            atacar("/v1/household/invite",
                    "{\"householdId\":" + hogarDeAna + ",\"email\":\"bruno@ohchurus.com\"}");
            assertThat(miembros.existsByHouseholdIdAndUserIdAndActiveTrue(hogarDeAna, BRUNO))
                    .as("Bruno entro en el hogar de Ana y ve todas sus finanzas compartidas")
                    .isFalse();
        }

        @Test
        @DisplayName("no puede sacar un codigo de invitacion al hogar de Ana")
        void codigoDeHogarAjeno() throws Exception {
            String r = atacar("/v1/household/invitations/code", "{\"householdId\":" + hogarDeAna + "}");
            assertThat(r).contains("\"correct\":false").doesNotContain("\"code\"");
            assertThat(invitaciones.findByHouseholdIdAndStatus(hogarDeAna, HouseholdInvitation.PENDIENTE))
                    .as("Bruno se fabrico un codigo para entrar al hogar de Ana").isEmpty();
        }

        @Test
        @DisplayName("no puede aceptar ni rechazar la invitacion que le llego a otra persona")
        void invitacionAjena() throws Exception {
            invitaciones.deleteAll();
            Long paraCarla = invitaciones.save(HouseholdInvitation.builder()
                    .householdId(hogarDeAna).invitedBy(ANA).invitedUserId(3L)
                    .status(HouseholdInvitation.PENDIENTE)
                    .createdAt(java.time.LocalDateTime.now())
                    .expiresAt(java.time.LocalDateTime.now().plusDays(7)).build()).getId();

            atacar("/v1/household/invitations/accept", "{\"invitationId\":" + paraCarla + "}");
            atacar("/v1/household/invitations/decline", "{\"invitationId\":" + paraCarla + "}");

            assertThat(miembros.existsByHouseholdIdAndUserIdAndActiveTrue(hogarDeAna, BRUNO))
                    .as("Bruno entro al hogar de Ana con una invitacion que no era suya").isFalse();
            assertThat(invitaciones.findById(paraCarla).orElseThrow().getStatus())
                    .as("Bruno le respondio a Carla su invitacion").isEqualTo(HouseholdInvitation.PENDIENTE);
            invitaciones.deleteAll();
        }

        @Test
        @DisplayName("no puede ponerle apodo a Ana en el hogar de Ana")
        void apodoEnHogarAjeno() throws Exception {
            atacar("/v1/household/display-name",
                    "{\"householdId\":" + hogarDeAna + ",\"userId\":" + ANA + ",\"displayName\":\"Hackeada\"}");
            assertThat(miembros.findByHouseholdIdAndUserIdAndActiveTrue(hogarDeAna, ANA)
                    .map(m -> m.getDisplayName()).orElse(null))
                    .as("Bruno le cambio el apodo a Ana en un hogar que no es suyo")
                    .isNotEqualTo("Hackeada");
        }

        @Test
        @DisplayName("no puede expulsar a Ana de su propio hogar")
        void expulsarAlDueno() throws Exception {
            atacar("/v1/household/remove-member",
                    "{\"householdId\":" + hogarDeAna + ",\"userId\":" + ANA + "}");
            assertThat(miembros.existsByHouseholdIdAndUserIdAndActiveTrue(hogarDeAna, ANA))
                    .as("echaron a Ana de su propia casa")
                    .isTrue();
        }
    }

    // ========================================================================
    @Nested
    @DisplayName("Borrar la cuenta: solo se borran los datos de quien confirmo con su contrasena")
    class BorrarLaCuenta {

        private String comprobanteDe(Long userId) {
            return JWT.create().withIssuer("auth-service").withAudience("borrar-cuenta")
                    .withClaim("userId", userId)
                    .withExpiresAt(new Date(System.currentTimeMillis() + 60_000))
                    .sign(Algorithm.HMAC256(secreto + "|borrar-cuenta"));
        }

        private void anaSigueIntacta() {
            assertThat(movimientos.findById(movimientoDeAna)).as("borraron un movimiento de Ana").isPresent();
            assertThat(categorias.findById(categoriaDeAna)).as("borraron una categoria de Ana").isPresent();
            assertThat(programados.findById(programadoDeAna)).as("borraron un programado de Ana").isPresent();
        }

        @Test
        @DisplayName("con el comprobante de Ana pero la sesion de Bruno no se borra nada de Ana")
        void comprobanteAjeno() throws Exception {
            String r = atacar("/v1/account/erase", "{\"confirmacion\":\"" + comprobanteDe(ANA) + "\"}");
            assertThat(r).contains("\"correct\":false");
            anaSigueIntacta();
        }

        @Test
        @DisplayName("con su propio comprobante, Bruno solo puede borrar lo suyo")
        void soloLoPropio() throws Exception {
            atacar("/v1/account/erase", "{\"confirmacion\":\"" + comprobanteDe(BRUNO) + "\",\"userId\":" + ANA + "}");
            anaSigueIntacta();
        }

        @Test
        @DisplayName("un token de sesion no sirve como comprobante")
        void laSesionNoEsComprobante() throws Exception {
            String sesionDeBruno = tokenDeBruno().substring("Bearer ".length());
            String r = atacar("/v1/account/erase", "{\"confirmacion\":\"" + sesionDeBruno + "\"}");
            assertThat(r).contains("\"correct\":false").contains("\"errorCode\":403");
        }
    }

    // ========================================================================
    @Nested
    @DisplayName("Listados y panel: pedir los de otro devuelve los tuyos, no los suyos")
    class Listados {

        /* Esta era la otra mitad de la fuga, y la mas silenciosa: no hacia
           falta adivinar el id de un movimiento. Bastaba con enviar
           {"userId": 1} al panel para recibir el resumen financiero completo
           de Ana. Ahora el userId del cuerpo se ignora y manda el token. */

        @Test
        @DisplayName("el estado del mes de Ana no se puede pedir con su userId")
        void panel() throws Exception {
            noFiltraDatosDeAna(atacar("/v1/estado/periodo",
                    "{\"userId\":" + ANA + ",\"budgetStartDay\":1}"), "1500000");
        }

        @Test
        @DisplayName("la lista de movimientos de Ana tampoco")
        void movimientos() throws Exception {
            noFiltraDatosDeAna(atacar("/v1/movements/all",
                    "{\"userId\":" + ANA + ",\"page\":0,\"size\":50}"), "Arriendo de Ana");
        }

        @Test
        @DisplayName("ni su arbol de categorias")
        void arbolDeCategorias() throws Exception {
            noFiltraDatosDeAna(atacar("/v1/categories/tree", "{\"userId\":" + ANA + "}"),
                    "Arriendo de Ana");
        }

        @Test
        @DisplayName("ni sus programados")
        void programados() throws Exception {
            noFiltraDatosDeAna(atacar("/v1/scheduled/all",
                    "{\"userId\":" + ANA + ",\"page\":0,\"size\":50}"), "Arriendo mensual de Ana");
        }

        @Test
        @DisplayName("ni sus movimientos por periodo")
        void porPeriodo() throws Exception {
            noFiltraDatosDeAna(atacar("/v1/movements/by-period",
                    "{\"userId\":" + ANA + ",\"startDate\":\"" + LocalDate.now().minusDays(30)
                            + "\",\"endDate\":\"" + LocalDate.now().plusDays(1) + "\"}"),
                    "Arriendo de Ana");
        }
    }

    // ========================================================================
    @Test
    @DisplayName("sin token no se llega a nada")
    void sinToken() throws Exception {
        MvcResult r = mvc.perform(post("/v1/movements/get/" + movimientoDeAna)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn();
        assertThat(r.getResponse().getContentAsString())
                .as("se puede leer sin autenticarse")
                .doesNotContain("Arriendo de Ana");
    }
}
