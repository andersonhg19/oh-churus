package com.ohchurus.budget.controller;

import com.ohchurus.budget.dto.input.BorrarMisDatosDTO;
import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.security.ConfirmacionDeBorrado;
import com.ohchurus.budget.service.impl.BorradoDeDatosService;
import com.ohchurus.budget.util.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * La cuenta de quien llama, vista desde budget: hoy solo borrar sus datos.
 *
 * No lo llama la app: lo llama auth-service cuando la persona borra su cuenta
 * (Ajustes > Privacidad y datos), con el token de la persona y un comprobante
 * firmado de que confirmo con su contrasena. Sin comprobante valido y de la
 * MISMA persona del token, no se borra nada.
 */
@RestController
@RequestMapping("/v1/account")
public class AccountController {

    private final BorradoDeDatosService borrado;
    private final ConfirmacionDeBorrado confirmaciones;

    public AccountController(BorradoDeDatosService borrado, ConfirmacionDeBorrado confirmaciones) {
        this.borrado = borrado;
        this.confirmaciones = confirmaciones;
    }

    @PostMapping(value = "/erase", produces = "application/json")
    public ResponseEntity<ResultDTO> borrarMisDatos(@Valid @RequestBody BorrarMisDatosDTO body) {
        Long yo = SecurityUtils.getAuthenticatedUserId();
        if (!confirmaciones.esValidaPara(body.getConfirmacion(), yo)) {
            return ResponseEntity.ok(new ResultDTO(false, "No se confirmó el borrado de la cuenta", 403));
        }
        return ResponseEntity.ok(borrado.borrarDatosDe(yo));
    }
}
