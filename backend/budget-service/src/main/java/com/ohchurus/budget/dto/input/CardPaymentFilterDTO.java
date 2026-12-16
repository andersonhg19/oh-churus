package com.ohchurus.budget.dto.input;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * Entre que fechas listar los pagos hechos a mis tarjetas. Las dos son
 * opcionales: sin fechas, todos. De quien son lo dice el token.
 */
@Getter
@Setter
@NoArgsConstructor
public class CardPaymentFilterDTO {
    private LocalDate startDate;
    private LocalDate endDate;
}
