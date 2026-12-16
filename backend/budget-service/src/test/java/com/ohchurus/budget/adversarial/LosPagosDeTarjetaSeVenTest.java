package com.ohchurus.budget.adversarial;

import com.fasterxml.jackson.databind.JsonNode;
import com.ohchurus.budget.enums.CategoryType;
import com.ohchurus.budget.repository.CardPaymentRepository;
import com.ohchurus.budget.repository.CardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Hice un pago de la tarjeta y no veo ningun registro de que lo hice."
 *
 * El pago ya se guardaba (oc_budget_card_payment), pero solo se veia como
 * "Ultimo pago" en Deudas. Ahora se lista (/v1/cards/payments) para mostrarlo
 * en Movimientos y en Deudas, SIN volverlo un movimiento: la compra con
 * tarjeta ya conto como gasto cuando se hizo (decision 3), asi que el pago no
 * puede bajar otra vez lo gastado, ni lo libre, ni la dona. "En tu cuenta" lo
 * sigue restando como antes (decision 19).
 */
@SpringBootTest
@DisplayName("Los pagos de tarjeta se ven, pero no se cuentan dos veces")
class LosPagosDeTarjetaSeVenTest extends EscenarioFinanciero {

    static final LocalDate REF = LocalDate.of(2026, 10, 10);
    static final String OCTUBRE = "{\"startDate\":\"2026-09-28\",\"endDate\":\"2026-10-27\"}";

    @Autowired CardRepository tarjetas;
    @Autowired CardPaymentRepository pagosDeTarjeta;

    Long salario, mercado, nu;

    @BeforeEach
    void montar() throws Exception {
        pagosDeTarjeta.deleteAll();
        tarjetas.deleteAll();
        salario = cat(ANDY, "Salario", CategoryType.INCOME, hogar);
        mercado = cat(ANDY, "Mercado", CategoryType.EXPENSE, hogar);
        mov(ANDY, salario, "3000000", LocalDate.of(2026, 10, 1), true);
        nu = ok(pedir(ANDY, "/v1/cards/save", "{\"name\":\"Nu\",\"color\":\"#820AD1\"}")).path("id").asLong();
        ok(pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + mercado
                + ",\"amount\":300000,\"date\":\"2026-10-03\",\"cardId\":" + nu + "}"));
    }

    JsonNode deAndy() throws Exception {
        return estado(ANDY, CORTE, REF, "PERSONA", ANDY);
    }

    JsonNode pagar(String fecha, String monto) throws Exception {
        return ok(pedir(ANDY, "/v1/cards/pay/" + nu, "{\"upTo\":\"" + fecha + "\",\"amount\":" + monto + "}"));
    }

    @Test
    @DisplayName("el pago queda en la lista con su tarjeta, su monto y su fecha")
    void elPagoSeVe() throws Exception {
        assertThat(ok(pedir(ANDY, "/v1/cards/payments", OCTUBRE)).size()).as("antes de pagar no hay nada").isZero();

        pagar("2026-10-08", "300000");

        JsonNode lista = ok(pedir(ANDY, "/v1/cards/payments", OCTUBRE));
        assertThat(lista.size()).isEqualTo(1);
        JsonNode p = lista.get(0);
        assertThat(p.path("cardId").asLong()).isEqualTo(nu);
        assertThat(p.path("cardName").asText()).isEqualTo("Nu");
        assertThat(p.path("cardColor").asText()).isEqualTo("#820AD1");
        assertThat(num(p.path("amount"))).isEqualByComparingTo("300000");
        assertThat(p.path("date").asText()).isEqualTo("2026-10-08");
    }

    @Test
    @DisplayName("pagar no crea un movimiento ni cambia lo gastado, lo libre ni la dona; en tu cuenta baja como antes")
    void elPagoNoSeCuentaDosVeces() throws Exception {
        JsonNode antes = deAndy();
        long movimientosAntes = movimientos.count();

        pagar("2026-10-08", "300000");

        JsonNode despues = deAndy();
        assertThat(movimientos.count()).as("el pago no es un movimiento").isEqualTo(movimientosAntes);
        assertThat(t(despues, "spent")).as("la compra ya conto el 3 de octubre")
                .isEqualByComparingTo(t(antes, "spent")).isEqualByComparingTo("300000");
        assertThat(t(despues, "freeToSpend")).isEqualByComparingTo(t(antes, "freeToSpend"));
        assertThat(num(categoria(despues, mercado).path("actual"))).as("la porcion de la dona no cambia")
                .isEqualByComparingTo(num(categoria(antes, mercado).path("actual")));
        assertThat(t(despues, "inAccount")).as("la plata salio del banco al pagar la tarjeta (decision 19)")
                .isEqualByComparingTo(t(antes, "inAccount").subtract(new BigDecimal("300000")));
        assertThat(t(despues, "paidToCards")).isEqualByComparingTo("300000");
    }

    @Test
    @DisplayName("solo los ve quien pago: ni la pareja del hogar ni un extrano")
    void soloLosVeQuienPago() throws Exception {
        pagar("2026-10-08", "300000");

        assertThat(ok(pedir(SAMY, "/v1/cards/payments", OCTUBRE)).size()).isZero();
        assertThat(ok(pedir(SAMY, "/v1/cards/payments", "{}")).size()).isZero();
        assertThat(ok(pedir(EXTRANO, "/v1/cards/payments", "{}")).size()).isZero();
    }

    @Test
    @DisplayName("se filtra por fechas, el mas reciente primero; sin fechas, todos")
    void porFechas() throws Exception {
        pagar("2026-10-05", "100000");
        pagar("2026-10-20", "50000");
        ok(pedir(ANDY, "/v1/movements/save", "{\"categoryId\":" + mercado
                + ",\"amount\":80000,\"date\":\"2026-11-02\",\"cardId\":" + nu + "}"));
        pagar("2026-11-03", "80000");

        JsonNode octubre = ok(pedir(ANDY, "/v1/cards/payments", OCTUBRE));
        assertThat(octubre.size()).isEqualTo(2);
        assertThat(octubre.get(0).path("date").asText()).isEqualTo("2026-10-20");
        assertThat(octubre.get(1).path("date").asText()).isEqualTo("2026-10-05");

        JsonNode todos = ok(pedir(ANDY, "/v1/cards/payments", null));
        assertThat(todos.size()).isEqualTo(3);
        assertThat(todos.get(0).path("date").asText()).isEqualTo("2026-11-03");

        assertThat(pedir(ANDY, "/v1/cards/payments", "{\"startDate\":\"2026-10-27\",\"endDate\":\"2026-09-28\"}")
                .path("correct").asBoolean()).as("fechas al reves").isFalse();
    }

    @Test
    @DisplayName("el pago de una tarjeta ya borrada se sigue viendo: el pago se hizo")
    void tarjetaBorrada() throws Exception {
        pagar("2026-10-08", "300000");
        ok(pedir(ANDY, "/v1/cards/delete/" + nu, "{}"));

        JsonNode lista = ok(pedir(ANDY, "/v1/cards/payments", OCTUBRE));
        assertThat(lista.size()).isEqualTo(1);
        assertThat(lista.get(0).path("cardName").asText()).isEqualTo("Nu");
    }
}
