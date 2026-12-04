package com.ohchurus.budget.adversarial;

import com.fasterxml.jackson.databind.JsonNode;
import com.ohchurus.budget.entity.Movement;
import com.ohchurus.budget.enums.CategoryType;
import com.ohchurus.budget.repository.ProvisionMonthRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ola 7.13 · la plata por separar de UN mes. Periodo 28-sep..27-oct-2026
 * (corte 28); el mercado lo ponen los dos, 600.000 cada uno, en la misma
 * categoria del hogar, y su presupuesto es 1.200.000.
 *
 * Invariantes (guia 02, plata por separar):
 *  1. Cambiar el valor de un mes mueve la bolsa, el presupuesto y lo libre por
 *     la diferencia; el mes siguiente vuelve al valor de siempre.
 *  2. "No aplica" es el valor 0; deshacer deja todo exactamente igual.
 *  3. Una compra dentro de la bolsa no mueve lo libre; la que se pasa lo baja
 *     solo por lo que excede, y se ve "pasado por".
 *  4. Ninguna bolsa genera pendiente, aunque tenga un valor propio.
 *  5. Lo pagado con el ahorro no se come la bolsa.
 *  6. Con otro calendario o si deja de ser bolsa, los valores propios se limpian.
 */
@SpringBootTest
@DisplayName("Plata por separar de un mes: valor propio, no aplica y deshacer")
class BolsaDelMesTest extends EscenarioFinanciero {

    static final LocalDate INI = LocalDate.of(2026, 9, 28);
    static final LocalDate FIN = LocalDate.of(2026, 10, 27);
    static final LocalDate REF = LocalDate.of(2026, 10, 10);
    static final LocalDate ANCLA = LocalDate.of(2026, 9, 1);
    /** La clave de la ocurrencia de octubre (mensual = el mes). */
    static final String OCT = "2026-10-01";

    @Autowired ProvisionMonthRepository bolsasDelMes;

    Long salario, mercado, ahorro, mercadoAndy, mercadoSamy;

    @BeforeEach
    void montar() throws Exception {
        bolsasDelMes.deleteAll();
        salario = cat(ANDY, "Salario", CategoryType.INCOME, hogar);
        mercado = cat(ANDY, "Mercado", CategoryType.EXPENSE, hogar);
        ahorro = cat(ANDY, "Ahorro", CategoryType.EXPENSE, hogar);
        mov(ANDY, salario, "5000000", LocalDate.of(2026, 10, 1), true);
        mercadoAndy = programar(ANDY, programado("Mercado refuerzo", mercado, "600000", "MONTHLY", ANCLA, 15, "PROVISION", null));
        mercadoSamy = programar(SAMY, programado("Mercado principal", mercado, "600000", "MONTHLY", ANCLA, 1, "PROVISION", null));
        asignar(mercado, hogar, ANDY, INI, FIN, "1200000");
    }

    JsonNode ajustar(Long quien, Long programado, String clave, String monto) throws Exception {
        return pedir(quien, "/v1/scheduled/provision-month/set", "{\"scheduledMovementId\":" + programado
                + ",\"periodKey\":\"" + clave + "\",\"amount\":" + monto + ",\"budgetStartDay\":" + CORTE + "}");
    }

    JsonNode deshacer(Long quien, Long programado, String clave) throws Exception {
        return pedir(quien, "/v1/scheduled/provision-month/undo", "{\"scheduledMovementId\":" + programado
                + ",\"periodKey\":\"" + clave + "\",\"budgetStartDay\":" + CORTE + "}");
    }

    BigDecimal asignado(Long categoria, LocalDate inicio) {
        return asignaciones.findAll().stream()
                .filter(a -> Boolean.TRUE.equals(a.getActive()) && categoria.equals(a.getCategoryId())
                        && inicio.equals(a.getPeriodStart()))
                .map(a -> a.getAllocatedAmount()).findFirst().orElse(null);
    }

    @Test
    @DisplayName("la fiesta: el mercado de Andy sube a 900.000 este mes y suben la bolsa, el presupuesto y lo que se separa")
    void cambiarElValorDelMes() throws Exception {
        JsonNode antes = hogarEn(ANDY, REF);
        ok(ajustar(ANDY, mercadoAndy, OCT, "900000"));
        JsonNode e = hogarEn(ANDY, REF);
        JsonNode m = categoria(e, mercado);
        assertThat(num(m.path("provision"))).isEqualByComparingTo("1500000");
        assertThat(asignado(mercado, INI)).isEqualByComparingTo("1500000");
        assertThat(t(antes, "freeToSpend").subtract(t(e, "freeToSpend")))
                .as("lo libre baja exactamente por la diferencia").isEqualByComparingTo("300000");
        JsonNode item = itemsDe(e, mercadoAndy).get(0);
        assertThat(item.path("adjusted").asBoolean()).isTrue();
        assertThat(num(item.path("baseAmount"))).isEqualByComparingTo("600000");
        assertThat(item.path("periodKey").asText()).isEqualTo(OCT);
    }

    @Test
    @DisplayName("el mes siguiente vuelve al valor de siempre: la copia del presupuesto no arrastra la fiesta")
    void elMesSiguienteVuelve() throws Exception {
        ok(ajustar(ANDY, mercadoAndy, OCT, "900000"));
        ok(pedir(ANDY, "/v1/budget-allocation/copy-previous",
                "{\"budgetStartDay\":" + CORTE + ",\"referenceDate\":\"2026-11-10\",\"automatic\":true}"));
        assertThat(asignado(mercado, LocalDate.of(2026, 10, 28))).isEqualByComparingTo("1200000");
        JsonNode nov = hogarEn(ANDY, LocalDate.of(2026, 11, 10));
        assertThat(num(categoria(nov, mercado).path("provision"))).isEqualByComparingTo("1200000");
    }

    @Test
    @DisplayName("no aplica (0): la bolsa y el presupuesto bajan, lo libre sube; deshacer deja todo exactamente igual")
    void noAplicaYDeshacer() throws Exception {
        JsonNode antes = hogarEn(ANDY, REF);
        ok(ajustar(ANDY, mercadoAndy, OCT, "0"));
        JsonNode e = hogarEn(ANDY, REF);
        assertThat(num(categoria(e, mercado).path("provision"))).isEqualByComparingTo("600000");
        assertThat(asignado(mercado, INI)).isEqualByComparingTo("600000");
        assertThat(t(e, "freeToSpend").subtract(t(antes, "freeToSpend"))).isEqualByComparingTo("600000");

        ok(deshacer(ANDY, mercadoAndy, OCT));
        JsonNode despues = hogarEn(ANDY, REF);
        assertThat(asignado(mercado, INI)).isEqualByComparingTo("1200000");
        assertThat(t(despues, "freeToSpend")).isEqualByComparingTo(t(antes, "freeToSpend"));
        assertThat(num(categoria(despues, mercado).path("provision"))).isEqualByComparingTo("1200000");
        assertThat(bolsasDelMes.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Samy puede ajustar el mercado de Andy (categoria del hogar) y poner el valor de siempre es deshacer")
    void laParejaAjustaYElValorDeSiempreNoEsExcepcion() throws Exception {
        ok(ajustar(SAMY, mercadoAndy, OCT, "700000"));
        assertThat(bolsasDelMes.findAll()).hasSize(1);
        ok(ajustar(SAMY, mercadoAndy, OCT, "700000"));
        assertThat(bolsasDelMes.findAll()).as("ajustar dos veces es lo mismo que una").hasSize(1);
        ok(ajustar(ANDY, mercadoAndy, OCT, "600000"));
        assertThat(bolsasDelMes.findAll()).isEmpty();
        assertThat(asignado(mercado, INI)).isEqualByComparingTo("1200000");
    }

    @Test
    @DisplayName("una compra dentro de la bolsa no mueve lo libre; la que se pasa lo baja solo por el exceso")
    void comprasYExceso() throws Exception {
        BigDecimal libre = t(hogarEn(ANDY, REF), "freeToSpend");
        mov(SAMY, mercado, "300000", LocalDate.of(2026, 10, 5), true);
        JsonNode e = hogarEn(ANDY, REF);
        assertThat(t(e, "freeToSpend")).isEqualByComparingTo(libre);
        assertThat(num(categoria(e, mercado).path("provisionLeft"))).isEqualByComparingTo("900000");

        mov(ANDY, mercado, "1000000", LocalDate.of(2026, 10, 20), true);
        e = hogarEn(ANDY, REF);
        assertThat(num(categoria(e, mercado).path("provisionLeft"))).isEqualByComparingTo("0");
        assertThat(num(categoria(e, mercado).path("provisionOver"))).isEqualByComparingTo("100000");
        assertThat(libre.subtract(t(e, "freeToSpend"))).as("solo el exceso").isEqualByComparingTo("100000");
    }

    @Test
    @DisplayName("lo pagado con el ahorro no se come la bolsa")
    void conElAhorroNoSeComeLaBolsa() throws Exception {
        Movement m = base(ANDY, mercado, "200000", LocalDate.of(2026, 10, 5), true, null, null);
        m.setFundedFromCategoryId(ahorro);
        movimientos.save(m);
        assertThat(num(categoria(hogarEn(ANDY, REF), mercado).path("provisionLeft"))).isEqualByComparingTo("1200000");
    }

    @Test
    @DisplayName("una bolsa con valor propio no genera ningun pendiente")
    void sinPendiente() throws Exception {
        ok(ajustar(ANDY, mercadoAndy, LocalDate.now().withDayOfMonth(1).toString(), "900000"));
        generar(ANDY, CORTE);
        generar(SAMY, CORTE);
        assertThat(pendientesDe(mercadoAndy)).isEmpty();
    }

    @Test
    @DisplayName("solo la plata por separar, solo un mes de su calendario y nunca negativo")
    void validaciones() throws Exception {
        Long luz = programar(ANDY, programado("Luz", mercado, "100000", "MONTHLY", ANCLA, 5, "PAYMENT", null));
        assertThat(ajustar(ANDY, luz, OCT, "0").path("correct").asBoolean()).isFalse();
        assertThat(ajustar(ANDY, mercadoAndy, "2026-10-15", "0").path("correct").asBoolean())
                .as("la clave de un mensual es el mes").isFalse();
        assertThat(ajustar(ANDY, mercadoAndy, OCT, "-1").path("correct").asBoolean()).isFalse();
        assertThat(ajustar(ANDY, 999999L, OCT, "0").path("correct").asBoolean()).isFalse();
        assertThat(bolsasDelMes.findAll()).isEmpty();
    }

    @Test
    @DisplayName("con corte 28, la bolsa del dia 28 de octubre mueve el presupuesto del periodo que empieza el 28")
    void elCorteDel28() throws Exception {
        Long dia28 = programar(ANDY, programado("Mercado del 28", mercado, "400000", "MONTHLY", ANCLA, 28, "PROVISION", null));
        LocalDate nov = LocalDate.of(2026, 10, 28);
        asignar(mercado, hogar, ANDY, nov, LocalDate.of(2026, 11, 27), "1600000");
        ok(ajustar(ANDY, dia28, OCT, "500000"));
        assertThat(asignado(mercado, nov)).isEqualByComparingTo("1700000");
        assertThat(asignado(mercado, INI)).as("el periodo anterior no se toca").isEqualByComparingTo("1200000");
    }

    @Test
    @DisplayName("si el programado cambia de dia o deja de ser bolsa, sus valores propios desde este mes se limpian")
    void cambiarElProgramadoLimpia() throws Exception {
        String esteMes = LocalDate.now().withDayOfMonth(1).toString();
        ok(ajustar(ANDY, mercadoAndy, esteMes, "900000"));
        assertThat(bolsasDelMes.findByScheduledMovementId(mercadoAndy)).hasSize(1);
        ok(pedir(ANDY, "/v1/scheduled/save", "{\"id\":" + mercadoAndy + ",\"name\":\"Mercado refuerzo\",\"categoryId\":"
                + mercado + ",\"amount\":600000,\"frequency\":\"MONTHLY\",\"startDate\":\"" + ANCLA
                + "\",\"dayOfMonth\":20,\"kind\":\"PROVISION\",\"budgetStartDay\":" + CORTE + "}"));
        assertThat(bolsasDelMes.findByScheduledMovementId(mercadoAndy)).isEmpty();
    }
}
