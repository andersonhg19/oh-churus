package com.ohchurus.budget.dto.input;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Solo el hogar. Quien lo pide sale del token. */
@Getter
@Setter
@NoArgsConstructor
public class HogarDTO {

    @NotNull(message = "es obligatorio")
    private Long householdId;
}
