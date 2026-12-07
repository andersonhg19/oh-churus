package com.ohchurus.auth.dto.input;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** "Olvide mi contrasena": solo el correo. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class OlvideMiClaveDTO {

    @NotBlank(message = "es obligatorio")
    @Size(max = 150, message = "no puede superar los 150 caracteres")
    private String email;
}
