package com.ohchurus.auth.dto.input;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** El token del correo y la contrasena nueva (misma politica que el registro). */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class RestablecerClaveDTO {

    @NotBlank(message = "es obligatorio")
    @Size(max = 200, message = "no es un código válido")
    private String token;

    @NotBlank(message = "es obligatorio")
    @Size(min = 8, max = 100, message = "debe tener entre 8 y 100 caracteres")
    @Pattern(regexp = UserRegisterDTO.CLAVE_CON_LETRA_Y_NUMERO, message = "debe tener al menos una letra y un numero")
    private String password;
}
