package com.ohchurus.budget.adversarial;

import com.fasterxml.jackson.databind.JsonNode;
import com.ohchurus.budget.entity.Movement;
import com.ohchurus.budget.enums.CategoryType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La integridad de los ahorros y de las categorias (dic. 2026):
 *
 * 1. Un ahorro es una cuenta que sigue existiendo aunque un mes no se toque:
 *    sale en Ahorros, en el total ahorrado y en "Pagado con" con su saldo, y
 *    un mes sin meta no cuenta como meta cumplida ni incumplida.
 * 2. Borrar o bajar un deposito no puede dejar el ahorro en negativo.
 * 3. Una categoria con programados vivos no se borra.
 *
 * Octubre de 2026 con corte 28 (del 28-sep al 27-oct), ya cerrado.
 */
@SpringBootTest
@DisplayName("Integridad: el ahorro siempre se ve, un deposito usado no se borra, una categoria con programados no se borra")
class LaIntegridadDeLosAhorrosTest extends EscenarioFinanciero {

    static final LocalDate REF = LocalDate.of(2026, 10, 10);
    static final LocalDate ANCLA = LocalDate.of(2026, 9, 5);

    Long casa, viaje, emergencias;

    @BeforeEach
    void montar() {
        casa = cat(ANDY, "Casa", CategoryType.EXPENSE, hogar);
        viaje = cat(ANDY, "Viaje", CategoryType.EXPENSE, hogar);
        emergencias = cat(ANDY, "Emergencias", CategoryType.EXPENSE, hogar);
    }

    Movement pagadoCon(Long quien, Long categoria, String monto, LocalDate fecha, Long ahorro) {
        Movement m = base(quien, categoria, monto, fecha, true, null, null);
        m.setFundedFromCategoryId(ahorro);
        return movimientos.save(m);
    }

    String editar(Long id, Long categoria, String monto, LocalDate fecha) {
        return "{\"id\":" + id + ",\"categoryId\":" + categoria + ",\"amount\":" + monto
                + ",\"date\":\"" + fecha + "\",\"description\":\"m\"}";
    }

    // ------------------------------------------------------------ 1. el ahorro siempre se ve

    @Test
    @DisplayName("un ahorro sin movimientos ni meta en el mes sigue en Ahorros, con su saldo, y suma en el total")
    void elAhorroSinMovimientosNoDesaparece() throws Exception {
        /* Viaje se ahorra una vez al ano (septiembre): en octubre no tiene fecha ni movimientos. */
        programar(ANDY, programado("Viaje", viaje, "300000", "ANNUAL", ANCLA, 5, "SAVING", null));
        mov(ANDY, viaje, "300000", ANCLA, true);

        JsonNode e = hogarEn(ANDY, REF);
        JsonNode v = categoria(e, viaje);
        assertThat(v).as("el ahorro no desaparece en un mes sin movimientos").isNotNull();
        assertThat(v.path("kind").asText()).isEqualTo("SAVING");
        assertThat(num(v.path("balance"))).as("con el saldo que trae").isEqualByComparingTo("300000");
        assertThat(t(e, "savingsBalance")).as("y suma en el total ahorrado").isEqualByComparingTo("300000");

        /* "Pagado con" sale de la misma lista, tambien en la vista de quien lo ahorra. */
        JsonNode deAndy = estado(ANDY, CORTE, REF, "PERSONA", ANDY);
        assertThat(categoria(deAndy, viaje)).as("se puede elegir en Pagado con").isNotNull();
        assertThat(num(categoria(deAndy, viaje).path("balance"))).isEqualByComparingTo("300000");
    }

    @Test
    @DisplayName("se puede pagar con un ahorro en un mes en que no se toco")
    void sePuedePagarConElAhorroQuietoDelMes() throws Exception {
        programar(ANDY, programado("Viaje", viaje, "300000", "ANNUAL", ANCLA, 5, "SAVING", null));
        mov(ANDY, viaje, "300000", ANCLA, true);

        ok(pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + casa + ",\"amount\":100000,\"date\":\""
                + REF + "\",\"description\":\"Tiquetes\",\"fundedFromCategoryId\":" + viaje + "}"));

        JsonNode e = hogarEn(ANDY, REF);
        assertThat(num(categoria(e, viaje).path("balance"))).isEqualByComparingTo("200000");
        assertThat(t(e, "fromSavings")).isEqualByComparingTo("100000");
    }

    @Test
    @DisplayName("un mes sin meta no es meta cumplida ni incumplida; las metas que si hay se cuentan igual que antes")
    void sinMetaNoSeCuentaEnElCierre() throws Exception {
        programar(ANDY, programado("Viaje", viaje, "300000", "ANNUAL", ANCLA, 5, "SAVING", null));
        mov(ANDY, viaje, "300000", ANCLA, true);
        programar(ANDY, programado("Emergencias", emergencias, "100000", "MONTHLY", ANCLA, 5, "SAVING", null));
        mov(ANDY, emergencias, "100000", LocalDate.of(2026, 10, 5), true);

        JsonNode e = hogarEn(ANDY, REF);
        assertThat(categoria(e, viaje).path("status").asText()).isEqualTo("SIN_META");
        assertThat(categoria(e, emergencias).path("status").asText()).isEqualTo("META_CUMPLIDA");
        assertThat(e.path("compliance").path("savingsGoalsMet").asInt()).as("solo la meta que existia").isEqualTo(1);
        assertThat(e.path("compliance").path("savingsGoalsMissed").asInt()).isZero();
    }

    @Test
    @DisplayName("el ahorro privado de la pareja no aparece en el hogar ni en lo mio")
    void elAhorroPrivadoAjenoNoSeFiltra() throws Exception {
        Long deSamy = cat(SAMY, "Ahorro de Samy", CategoryType.EXPENSE, null);
        programar(SAMY, programado("Lo de Samy", deSamy, "50000", "ANNUAL", ANCLA, 5, "SAVING", null));
        mov(SAMY, deSamy, "50000", ANCLA, true);

        assertThat(categoria(hogarEn(ANDY, REF), deSamy)).isNull();
        assertThat(categoria(estado(ANDY, CORTE, REF, "PERSONA", ANDY), deSamy)).isNull();
        assertThat(categoria(estado(SAMY, CORTE, REF, "PERSONA", SAMY), deSamy)).as("pero Samy si lo ve").isNotNull();
    }

    // ------------------------------------------------------------ 2. un deposito usado no se borra

    @Test
    @DisplayName("borrar un deposito cuya plata ya se uso se rechaza y no borra nada")
    void borrarUnDepositoUsado() throws Exception {
        Long deposito = mov(ANDY, viaje, "300000", ANCLA, true);
        pagadoCon(ANDY, casa, "200000", REF, viaje);

        JsonNode r = pedir(ANDY, "/v1/movements/delete/" + deposito, null);
        assertThat(r.path("correct").asBoolean()).isFalse();
        assertThat(r.path("errorCode").asInt()).isEqualTo(400);
        assertThat(r.path("message").asText()).contains("No se puede borrar este depósito");
        assertThat(movimientos.findById(deposito).orElseThrow().getActive()).as("sigue ahi").isTrue();
    }

    @Test
    @DisplayName("borrar un deposito que no deja el ahorro en negativo si se puede")
    void borrarUnDepositoQueSobra() throws Exception {
        mov(ANDY, viaje, "300000", ANCLA, true);
        Long otro = mov(ANDY, viaje, "100000", ANCLA, true);
        pagadoCon(ANDY, casa, "200000", REF, viaje);

        ok(pedir(ANDY, "/v1/movements/delete/" + otro, null));
        assertThat(movimientos.findById(otro).orElseThrow().getActive()).isFalse();
    }

    @Test
    @DisplayName("bajar, mover o volver pendiente un deposito usado se rechaza; bajarlo sin quedar en negativo si se puede")
    void editarUnDepositoUsado() throws Exception {
        Long deposito = mov(ANDY, viaje, "300000", ANCLA, true);
        pagadoCon(ANDY, casa, "200000", REF, viaje);

        JsonNode bajar = pedir(ANDY, "/v1/movements/save", editar(deposito, viaje, "100000", ANCLA));
        assertThat(bajar.path("correct").asBoolean()).isFalse();
        assertThat(bajar.path("message").asText()).contains("ya se usó parte de ese dinero");

        JsonNode mover = pedir(ANDY, "/v1/movements/save", editar(deposito, emergencias, "300000", ANCLA));
        assertThat(mover.path("correct").asBoolean()).as("moverlo a otra categoria tambien lo saca del ahorro").isFalse();

        JsonNode pendiente = pedir(ANDY, "/v1/movements/save", "{\"id\":" + deposito + ",\"categoryId\":" + viaje
                + ",\"amount\":300000,\"date\":\"" + ANCLA + "\",\"confirmed\":false}");
        assertThat(pendiente.path("correct").asBoolean()).isFalse();

        Movement igual = movimientos.findById(deposito).orElseThrow();
        assertThat(igual.getAmount()).isEqualByComparingTo("300000");
        assertThat(igual.getCategoryId()).isEqualTo(viaje);
        assertThat(igual.getConfirmed()).isTrue();

        ok(pedir(ANDY, "/v1/movements/save", editar(deposito, viaje, "250000", ANCLA)));
        assertThat(movimientos.findById(deposito).orElseThrow().getAmount()).isEqualByComparingTo("250000");
    }

    // ------------------------------------------------------------ 3. categoria con programados

    @Test
    @DisplayName("una categoria con programados activos no se borra: dice cuantos y que hacer")
    void laCategoriaConProgramadosNoSeBorra() throws Exception {
        Long gimnasio = cat(ANDY, "Gimnasio", CategoryType.EXPENSE, hogar);
        Long uno = programar(ANDY, programado("Gimnasio", gimnasio, "150000", "MONTHLY", ANCLA, 5, "PAYMENT", null));
        programar(ANDY, programado("Clases", gimnasio, "80000", "MONTHLY", ANCLA, 9, "PAYMENT", null));

        JsonNode r = pedir(ANDY, "/v1/categories/delete/" + gimnasio, null);
        assertThat(r.path("correct").asBoolean()).isFalse();
        assertThat(r.path("errorCode").asInt()).isEqualTo(400);
        assertThat(r.path("message").asText()).contains("2 programados activos").contains("otra categoría");
        assertThat(categorias.findById(gimnasio).orElseThrow().getActive()).isTrue();

        /* Sin programados (y sin movimientos) ya se puede. */
        programados.findAll().forEach(p -> { p.setActive(false); programados.save(p); });
        assertThat(programados.findById(uno).orElseThrow().getActive()).isFalse();
        ok(pedir(ANDY, "/v1/categories/delete/" + gimnasio, null));
        assertThat(categorias.findById(gimnasio).orElseThrow().getActive()).isFalse();
    }

    @Test
    @DisplayName("un ahorro con el que se pagan programados tampoco se borra")
    void elAhorroQuePagaProgramadosNoSeBorra() throws Exception {
        programar(ANDY, programado("Cuota", casa, "100000", "MONTHLY", ANCLA, 5, "PAYMENT",
                "\"fundedFromCategoryId\":" + viaje));

        JsonNode r = pedir(ANDY, "/v1/categories/delete/" + viaje, null);
        assertThat(r.path("correct").asBoolean()).isFalse();
        assertThat(r.path("message").asText()).contains("1 programado activo");
    }
}
