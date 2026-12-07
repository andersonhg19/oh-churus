package com.ohchurus.budget.dto.input;

import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Responder a una invitacion: la que me llego por correo (invitationId) o la
 * del codigo que me compartieron (code). Quien responde sale del token.
 */
@Getter
@Setter
@NoArgsConstructor
public class InvitacionRespuestaDTO {

    private Long invitationId;

    @Size(max = 20, message = "no es un código válido")
    private String code;
}
