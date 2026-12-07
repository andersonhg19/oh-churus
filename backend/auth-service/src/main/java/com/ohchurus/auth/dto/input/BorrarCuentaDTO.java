package com.ohchurus.auth.dto.input;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Borrar la propia cuenta: la contrasena actual y la palabra BORRAR. No lleva
 * id: la cuenta es la del token, siempre.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class BorrarCuentaDTO {

    @NotBlank(message = "es obligatorio")
    @Size(max = 100, message = "no puede superar los 100 caracteres")
    private String password;

    @NotBlank(message = "es obligatorio")
    @Size(max = 20, message = "no puede superar los 20 caracteres")
    private String confirmacion;
}
