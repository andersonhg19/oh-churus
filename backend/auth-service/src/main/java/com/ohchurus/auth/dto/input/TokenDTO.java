package com.ohchurus.auth.dto.input;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Un token de un solo uso (el del enlace del correo). */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class TokenDTO {

    @NotBlank(message = "es obligatorio")
    @Size(max = 200, message = "no es un código válido")
    private String token;
}
