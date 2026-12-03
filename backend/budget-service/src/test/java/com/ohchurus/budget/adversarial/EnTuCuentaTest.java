package com.ohchurus.budget.adversarial;

import com.fasterxml.jackson.databind.JsonNode;
import com.ohchurus.budget.entity.Card;
import com.ohchurus.budget.entity.CardPayment;
import com.ohchurus.budget.entity.Movement;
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
 * Ola 7.12 · "En tu cuenta": lo que deberia haber en el banco hoy, para
 * compararlo con el saldo real. Es distinto de lo libre (despues de pagar
 * todo): no resta lo que falta pagar ni la plata por separar, y solo cuenta lo
 * que de verdad salio del banco.
 */
@SpringBootTest
@DisplayName("En tu cuenta: lo que deberia haber en el banco hoy")
class EnTuCuentaTest extends EscenarioFinanciero {

    static final LocalDate REF = LocalDate.of(2026, 10, 10);
    static final LocalDate ANCLA = LocalDate.of(2026, 9, 1);

    @Autowired CardRepository tarjetas;
    @Autowired CardPaymentRepository pagosDeTarjeta;

    Long salario, casa, mercado, ahorro;

    @BeforeEach
    void montar() {
        pagosDeTarjeta.deleteAll();
        tarjetas.deleteAll();
        salario = cat(ANDY, "Salario", CategoryType.INCOME, hogar);
        casa = cat(ANDY, "Casa", CategoryType.EXPENSE, hogar);
        mercado = cat(ANDY, "Mercado", CategoryType.EXPENSE, hogar);
        ahorro = cat(ANDY, "Ahorro", CategoryType.EXPENSE, hogar);
        mov(ANDY, salario, "3000000", LocalDate.of(2026, 10, 1), true);
    }

    JsonNode deAndy() throws Exception {
        return estado(ANDY, CORTE, REF, "PERSONA", ANDY);
    }

    @Test
    @DisplayName("lo pagado y lo ahorrado salen de la cuenta; lo que falta pagar y la bolsa no")
    void soloLoQueSalio() throws Exception {
        Long ahorroMes = programar(ANDY, programado("Ahorro", ahorro, "500000", "MONTHLY", ANCLA, 5, "SAVING", null));
        programar(ANDY, programado("Mercado", mercado, "400000", "MONTHLY", ANCLA, 1, "PROVISION", null));
        mov(ANDY, casa, "1000000", LocalDate.of(2026, 10, 2), true);
        movimientos.save(base(ANDY, ahorro, "500000", LocalDate.of(2026, 10, 5), true, ahorroMes, LocalDate.of(2026, 10, 1)));
        mov(ANDY, casa, "200000", LocalDate.of(2026, 10, 20), false);
        JsonNode e = deAndy();
        assertThat(t(e, "inAccount")).isEqualByComparingTo("1500000");
        assertThat(t(e, "freeToSpend")).as("lo libre si resta lo pendiente y la bolsa")
                .isEqualByComparingTo("900000");
    }

    @Test
    @DisplayName("una compra con tarjeta no sale del banco; el pago de la tarjeta si")
    void laTarjetaSaleAlPagarla() throws Exception {
        Long nu = tarjetas.save(Card.builder().userId(ANDY).name("Nu").credit(BigDecimal.ZERO).active(true).build()).getId();
        Movement compra = base(ANDY, mercado, "300000", LocalDate.of(2026, 10, 3), true, null, null);
        compra.setCardId(nu);
        movimientos.save(compra);
        assertThat(t(deAndy(), "inAccount")).isEqualByComparingTo("3000000");
        assertThat(t(deAndy(), "spent")).as("la compra si es gasto del mes").isEqualByComparingTo("300000");

        pagosDeTarjeta.save(CardPayment.builder().cardId(nu).userId(ANDY).amount(new BigDecimal("300000"))
                .paymentDate(LocalDate.of(2026, 10, 8)).build());
        JsonNode e = deAndy();
        assertThat(t(e, "inAccount")).isEqualByComparingTo("2700000");
        assertThat(t(e, "paidToCards")).isEqualByComparingTo("300000");
    }

    @Test
    @DisplayName("lo pagado con el ahorro no sale de la cuenta del mes")
    void conElAhorroNoSale() throws Exception {
        Movement arreglo = base(ANDY, casa, "800000", LocalDate.of(2026, 10, 4), true, null, null);
        arreglo.setFundedFromCategoryId(ahorro);
        movimientos.save(arreglo);
        assertThat(t(deAndy(), "inAccount")).isEqualByComparingTo("3000000");
    }

    @Test
    @DisplayName("lo de Samy no baja la cuenta de Andy")
    void cadaUnoSuCuenta() throws Exception {
        mov(SAMY, casa, "700000", LocalDate.of(2026, 10, 2), true);
        assertThat(t(deAndy(), "inAccount")).isEqualByComparingTo("3000000");
    }
}
