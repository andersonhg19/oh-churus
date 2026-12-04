package com.ohchurus.budget.dto.input;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Ola 7.13: el valor de una bolsa (programado PROVISION) en UN mes.
 * amount = 0 es "no aplica este mes". Para deshacer basta la referencia.
 * El dia de corte dice en que periodo se mueve el presupuesto.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class BolsaDelMesDTO {

    @NotNull(message = "es obligatorio")
    private Long scheduledMovementId;

    /** La clave de la ocurrencia (periodKey de los elementos del estado). */
    @NotNull(message = "es obligatorio")
    private LocalDate periodKey;

    private BigDecimal amount;

    private Integer budgetStartDay;
}
