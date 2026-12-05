package com.ohchurus.budget.util;

import com.ohchurus.budget.entity.Movement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Que movimiento suma: una sola regla para toda la app")
class ComputablesTest {

    private static Movement mov(Boolean activo, Long padre, String monto) {
        Movement m = new Movement();
        m.setActive(activo);
        m.setParentMovementId(padre);
        m.setAmount(monto == null ? null : new BigDecimal(monto));
        return m;
    }

    @Test
    @DisplayName("suma el movimiento vivo y sin padre; nada mas")
    void queSuma() {
        assertThat(Computables.suma(null)).isFalse();
        assertThat(Computables.suma(mov(false, null, "10"))).as("borrado").isFalse();
        assertThat(Computables.suma(mov(true, 5L, "10"))).as("detalle de otro").isFalse();
        assertThat(Computables.suma(mov(true, null, "10"))).isTrue();
        assertThat(Computables.suma(mov(null, null, "10"))).as("sin marca de activo no se da por borrado").isTrue();
    }

    @Test
    @DisplayName("un importe nulo cuenta como cero, nunca rompe una suma")
    void importeSeguro() {
        assertThat(Computables.importe(null)).isZero();
        assertThat(Computables.importe(mov(true, null, null))).isZero();
        assertThat(Computables.importe(mov(true, null, "1500"))).isEqualByComparingTo("1500");
    }
}
