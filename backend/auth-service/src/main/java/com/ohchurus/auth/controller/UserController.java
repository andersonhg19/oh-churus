package com.ohchurus.auth.controller;

import com.ohchurus.auth.dto.input.BorrarCuentaDTO;
import com.ohchurus.auth.dto.input.UserFilterDTO;
import com.ohchurus.auth.dto.input.UserSaveDTO;
import com.ohchurus.auth.dto.output.ResultDTO;
import com.ohchurus.auth.service.UserService;
import com.ohchurus.auth.service.impl.BorradoDeCuentaService;
import com.ohchurus.auth.service.impl.RecuperacionDeCuentaService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/users")
public class UserController {

    private final UserService userService;
    private final RecuperacionDeCuentaService recuperacion;
    private final BorradoDeCuentaService borrado;

    public UserController(UserService userService, RecuperacionDeCuentaService recuperacion,
                          BorradoDeCuentaService borrado) {
        this.userService = userService;
        this.recuperacion = recuperacion;
        this.borrado = borrado;
    }

    /** Manda (otra vez) el enlace para verificar MI correo. Sin cuerpo: soy yo, por el token. */
    @PostMapping(value = "/email/send-verification", produces = "application/json")
    public ResponseEntity<ResultDTO> enviarVerificacion() {
        return ResponseEntity.ok(recuperacion.enviarVerificacion());
    }

    /**
     * Borrar MI cuenta y mis datos (doble confirmacion: contrasena + BORRAR).
     * No recibe id: siempre es la cuenta del token. Ver BorradoDeCuentaService.
     */
    @PostMapping(value = "/delete-account", produces = "application/json")
    public ResponseEntity<ResultDTO> borrarMiCuenta(@Valid @RequestBody BorrarCuentaDTO body,
                                                     HttpServletRequest peticion) {
        return ResponseEntity.ok(borrado.borrarMiCuenta(body.getPassword(), body.getConfirmacion(),
                peticion.getHeader(HttpHeaders.AUTHORIZATION)));
    }

    @PostMapping(value = "/save", produces = "application/json")
    public ResponseEntity<ResultDTO> save(@Valid @RequestBody UserSaveDTO dto) {
        return ResponseEntity.ok(userService.saveAndUpdate(dto));
    }

    @PostMapping(value = "/get/{id}", produces = "application/json")
    public ResponseEntity<ResultDTO> getById(@PathVariable Long id) {
        return ResponseEntity.ok(userService.getById(id));
    }

    @PostMapping(value = "/all", produces = "application/json")
    public ResponseEntity<ResultDTO> getAll(@Valid @RequestBody UserFilterDTO filter) {
        return ResponseEntity.ok(userService.getAll(filter));
    }

    @PostMapping(value = "/delete/{id}", produces = "application/json")
    public ResponseEntity<ResultDTO> delete(@PathVariable Long id) {
        return ResponseEntity.ok(userService.delete(id));
    }
}
