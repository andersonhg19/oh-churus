package com.ohchurus.auth.controller;

import com.ohchurus.auth.config.CapacidadesDeLaInstalacion;
import com.ohchurus.auth.dto.input.AuthenticationRequest;
import com.ohchurus.auth.dto.input.OlvideMiClaveDTO;
import com.ohchurus.auth.dto.input.RestablecerClaveDTO;
import com.ohchurus.auth.dto.input.TokenDTO;
import com.ohchurus.auth.service.impl.RecuperacionDeCuentaService;
import com.ohchurus.auth.dto.input.AuthenticationResponse;
import com.ohchurus.auth.dto.input.UserRegisterDTO;
import com.ohchurus.auth.dto.output.ResultDTO;
import com.ohchurus.auth.security.DemasiadosIntentosException;
import com.ohchurus.auth.security.FrenoDeEntradaPublica;
import com.ohchurus.auth.security.IpDelCliente;
import com.ohchurus.auth.service.AuthenticationService;
import com.ohchurus.auth.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/auth")
public class AuthenticationController {

    private final AuthenticationService authenticationService;
    private final UserService userService;
    private final CapacidadesDeLaInstalacion capacidades;
    private final RecuperacionDeCuentaService recuperacion;
    private final FrenoDeEntradaPublica freno;

    public AuthenticationController(AuthenticationService authenticationService, UserService userService,
                                    CapacidadesDeLaInstalacion capacidades,
                                    RecuperacionDeCuentaService recuperacion,
                                    FrenoDeEntradaPublica freno) {
        this.authenticationService = authenticationService;
        this.userService = userService;
        this.capacidades = capacidades;
        this.recuperacion = recuperacion;
        this.freno = freno;
    }

    private String ip(HttpServletRequest peticion) {
        return IpDelCliente.de(peticion, freno.proxiesDeConfianza());
    }

    static final String REGISTRO_CERRADO =
            "El registro de cuentas nuevas está cerrado en esta instalación. Pídele una cuenta a quien la administra.";

    /**
     * Que deja hacer esta instalacion (registro, correo, borrar la cuenta).
     * Publica y sin datos de nadie: la pantalla de entrar la necesita antes
     * de que haya sesion para saber que botones pintar.
     */
    @PostMapping(value = "/capacidades", produces = "application/json")
    public ResponseEntity<ResultDTO> capacidades() {
        return ResponseEntity.ok(new ResultDTO(capacidades.resumen()));
    }

    @PostMapping(value = "/password/forgot", produces = "application/json")
    public ResponseEntity<ResultDTO> olvideMiClave(@Valid @RequestBody OlvideMiClaveDTO body,
                                                   HttpServletRequest peticion) {
        /* El freno responde igual exista o no el correo: no delata cuentas. */
        if (!freno.olvidoPermitido(ip(peticion), body.getEmail())) {
            return ResponseEntity.ok(new ResultDTO(false, DEMASIADOS_INTENTOS, 429));
        }
        return ResponseEntity.ok(recuperacion.olvideMiClave(body.getEmail()));
    }

    /**
     * ¿Este token sigue valiendo? Si llega aqui, si: el filtro ya comprobo la
     * firma, la caducidad y que no se haya revocado (cambio o recuperacion de
     * la contrasena, cuenta borrada o desactivada). Lo usa budget-service para
     * no aceptar tokens revocados (VigenciaDeSesiones); solo dice algo del
     * token de quien pregunta, nunca de otra persona.
     */
    @PostMapping(value = "/sesion", produces = "application/json")
    public ResponseEntity<ResultDTO> sesionVigente() {
        return ResponseEntity.ok(new ResultDTO(true, "Sesión vigente", 0));
    }

    @PostMapping(value = "/password/reset", produces = "application/json")
    public ResponseEntity<ResultDTO> restablecerClave(@Valid @RequestBody RestablecerClaveDTO body) {
        return ResponseEntity.ok(recuperacion.restablecerClave(body.getToken(), body.getPassword()));
    }

    @PostMapping(value = "/email/verify", produces = "application/json")
    public ResponseEntity<ResultDTO> verificarCorreo(@Valid @RequestBody TokenDTO body) {
        return ResponseEntity.ok(recuperacion.verificarCorreo(body.getToken()));
    }

    @PostMapping(value = "/login", produces = "application/json")
    public ResponseEntity<ResultDTO> login(@Valid @RequestBody AuthenticationRequest request,
                                           HttpServletRequest peticion) {
        String ip = ip(peticion);
        /* Por IP, ademas del limite por correo: quien prueba una clave contra
           muchos correos no choca con el de cada correo. */
        if (freno.loginBloqueado(ip)) {
            return ResponseEntity.ok(new ResultDTO(false, DEMASIADOS_INTENTOS, 429));
        }
        try {
            AuthenticationResponse response = authenticationService.authenticate(request);
            return ResponseEntity.ok(new ResultDTO(response));
        } catch (BadCredentialsException e) {
            freno.loginFallido(ip);
            /* El mismo mensaje exista o no el correo: no se confirma quien
               tiene cuenta. */
            return ResponseEntity.ok(new ResultDTO(false, CREDENCIALES_INCORRECTAS, 101));
        } catch (DemasiadosIntentosException e) {
            return ResponseEntity.ok(new ResultDTO(false, DEMASIADOS_INTENTOS, 429));
        }
    }

    static final String CREDENCIALES_INCORRECTAS = "Correo o contraseña incorrectos";
    static final String DEMASIADOS_INTENTOS = "Demasiados intentos. Espera unos minutos y vuelve a intentarlo.";

    /**
     * Alta publica.
     *
     * Dos arreglos en el mismo sitio:
     *
     * 1. SEGURIDAD: recibe UserRegisterDTO, que no tiene campo "id". Antes
     *    recibia UserSaveDTO y llamaba a saveAndUpdate, asi que enviando un id
     *    se ACTUALIZABA a otro usuario —sin token, porque esta ruta es
     *    publica— cambiandole correo y contrasena.
     *
     * 2. FLUJO: devuelve lo mismo que /login (token incluido). El frontend ya
     *    esperaba eso (AuthContext.register lee authData.token), pero el
     *    backend devolvia el usuario sin token, asi que registrarse dejaba a
     *    la persona con una sesion vacia.
     */
    @PostMapping(value = "/register", produces = "application/json")
    public ResponseEntity<ResultDTO> register(@Valid @RequestBody UserRegisterDTO request,
                                              HttpServletRequest peticion) {
        /* Registro abierto solo si la instalacion lo dice (REGISTRO_ABIERTO).
           En la de la familia, cerrado: las cuentas las crea el admin. */
        if (!capacidades.registroAbierto()) {
            return ResponseEntity.ok(new ResultDTO(false, REGISTRO_CERRADO, 403));
        }
        /* Sin freno se podian crear cuentas en bucle, o probar correos para
           saber cuales tienen cuenta ("ese correo no esta disponible"). */
        if (!freno.registroPermitido(ip(peticion), request.getEmail())) {
            return ResponseEntity.ok(new ResultDTO(false, DEMASIADOS_INTENTOS, 429));
        }
        ResultDTO creado = userService.register(request);
        if (!creado.isCorrect()) {
            return ResponseEntity.ok(creado);
        }
        /* Con SMTP, el enlace para verificar el correo sale ya. Sin SMTP no
           pasa nada: verificar no es requisito para entrar. */
        recuperacion.enviarVerificacionAlCorreo(request.getEmail());
        try {
            AuthenticationResponse sesion = authenticationService.authenticate(
                    new AuthenticationRequest(request.getEmail(), request.getPassword()));
            return ResponseEntity.ok(new ResultDTO(sesion));
        } catch (DemasiadosIntentosException e) {
            /* Raro pero posible: alguien fallo logins con ese correo antes de
               que existiera la cuenta. La cuenta ya quedo creada. */
            return ResponseEntity.ok(new ResultDTO(false,
                    "Tu cuenta quedó creada, pero hubo demasiados intentos con ese correo. "
                            + "Espera unos minutos e inicia sesión.", 429));
        }
    }
}
