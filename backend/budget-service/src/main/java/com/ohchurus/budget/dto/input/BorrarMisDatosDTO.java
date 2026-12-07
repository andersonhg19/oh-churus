package com.ohchurus.budget.dto.input;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Cuerpo de /v1/account/erase: el comprobante firmado por auth-service de que
 * la persona confirmo con su contrasena. Sin el no se borra nada.
 */
@Getter
@Setter
@NoArgsConstructor
public class BorrarMisDatosDTO {

    @NotBlank(message = "es obligatorio")
    @Size(max = 2000, message = "no es un comprobante válido")
    private String confirmacion;
}
