package com.ohchurus.auth.service.impl;

import com.ohchurus.auth.client.DatosFinancieros;
import com.ohchurus.auth.config.CapacidadesDeLaInstalacion;
import com.ohchurus.auth.dto.output.ResultDTO;
import com.ohchurus.auth.entity.AuditLog;
import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.repository.AuditLogRepository;
import com.ohchurus.auth.repository.TokenDeUnSoloUsoRepository;
import com.ohchurus.auth.repository.UserRepository;
import com.ohchurus.auth.security.ConfirmacionDeBorrado;
import com.ohchurus.auth.security.LimiteDeIntentosDeLogin;
import com.ohchurus.auth.service.CambioAuditable;
import com.ohchurus.auth.util.SecurityUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Borrar la propia cuenta desde la app (Apple 5.1.1(v), Google Play y el
 * derecho de supresion de la Ley 1581).
 *
 * DOBLE CONFIRMACION: la contrasena actual Y escribir la palabra BORRAR. Y
 * ademas la instalacion tiene que tenerlo habilitado
 * (BORRAR_CUENTA_HABILITADO): en la de la familia viene apagado.
 *
 * ORDEN: primero budget-service borra los datos financieros (con un
 * comprobante firmado de que se confirmo con la contrasena). Solo si budget
 * dice que lo hizo se anonimiza la cuenta aqui. Si budget falla, no se toca
 * nada y la persona puede reintentar.
 *
 * LA CUENTA NO SE BORRA FISICAMENTE: se ANONIMIZA. Nombre "Cuenta borrada",
 * correo inventado (cuenta-borrada-<id>@borrada.invalid), contrasena
 * imposible, sin roles, inactiva. Asi los movimientos del hogar que la otra
 * persona conserva (los pagados en categorias comunes) siguen apuntando a un
 * id que existe pero que ya no dice de quien era. El correo real queda libre
 * para registrarse de nuevo.
 *
 * Nunca toca la cuenta de otra persona: solo la del token.
 */
@Slf4j
@Service
@Transactional
public class BorradoDeCuentaService {

    public static final String PALABRA = "BORRAR";
    static final String NOMBRE_BORRADO = "Cuenta borrada";
    static final String DESHABILITADO =
            "En esta instalación no se puede borrar la cuenta desde la app. "
                    + "Pídeselo a quien administra la app.";

    private final CapacidadesDeLaInstalacion capacidades;
    private final UserRepository usuarios;
    private final TokenDeUnSoloUsoRepository tokens;
    private final AuditLogRepository auditoria;
    private final PasswordEncoder cifrador;
    private final LimiteDeIntentosDeLogin limite;
    private final ConfirmacionDeBorrado confirmaciones;
    private final DatosFinancieros datosFinancieros;
    private final ApplicationEventPublisher eventos;

    public BorradoDeCuentaService(CapacidadesDeLaInstalacion capacidades,
                                  UserRepository usuarios,
                                  TokenDeUnSoloUsoRepository tokens,
                                  AuditLogRepository auditoria,
                                  PasswordEncoder cifrador,
                                  LimiteDeIntentosDeLogin limite,
                                  ConfirmacionDeBorrado confirmaciones,
                                  DatosFinancieros datosFinancieros,
                                  ApplicationEventPublisher eventos) {
        this.capacidades = capacidades;
        this.usuarios = usuarios;
        this.tokens = tokens;
        this.auditoria = auditoria;
        this.cifrador = cifrador;
        this.limite = limite;
        this.confirmaciones = confirmaciones;
        this.datosFinancieros = datosFinancieros;
        this.eventos = eventos;
    }

    /**
     * @param autorizacion la cabecera Authorization de la peticion, para
     *                     reenviarla a budget-service
     */
    public ResultDTO borrarMiCuenta(String clave, String palabra, String autorizacion) {
        if (!capacidades.borradoDeCuentaHabilitado()) {
            return new ResultDTO(false, DESHABILITADO, 403);
        }
        Long yo = SecurityUtils.getAuthenticatedUserId();
        Optional<User> cuenta = yo == null ? Optional.empty() : usuarios.findByIdWithRoles(yo)
                .filter(u -> Boolean.TRUE.equals(u.getActive()));
        if (cuenta.isEmpty()) {
            return new ResultDTO(false, "Usuario no encontrado", 103);
        }
        User u = cuenta.get();

        if (palabra == null || !PALABRA.equalsIgnoreCase(palabra.trim())) {
            return new ResultDTO(false, "Para confirmar, escribe la palabra " + PALABRA + ".", 400);
        }
        /* La contrasena cuenta como un intento de login: probar claves aqui no
           puede ser un atajo para saltarse el limite de /login. */
        if (limite.estaBloqueado(u.getEmail())) {
            return new ResultDTO(false, "Demasiados intentos. Espera unos minutos y vuelve a intentarlo.", 429);
        }
        if (clave == null || !cifrador.matches(clave, u.getPassword())) {
            limite.registrarFallo(u.getEmail());
            return new ResultDTO(false, "La contraseña no es correcta", 400);
        }
        if (u.tieneRol(SecurityUtils.ROL_ADMIN) && usuarios.contarActivosConRol(SecurityUtils.ROL_ADMIN) <= 1) {
            return new ResultDTO(false,
                    "Eres la única cuenta administradora. Dale el rol de administrador a otra persona antes de borrar la tuya.",
                    400);
        }

        if (!datosFinancieros.borrarDatosDe(autorizacion, confirmaciones.emitir(u.getId()))) {
            return new ResultDTO(false,
                    "No se pudieron borrar tus datos. No se borró nada; intenta de nuevo en un momento.", 502);
        }

        String anonimo = correoAnonimo(u.getId());
        String correoReal = u.getEmail();
        u.setName(NOMBRE_BORRADO);
        u.setEmail(anonimo);
        u.setPassword(cifrador.encode(UUID.randomUUID().toString() + UUID.randomUUID()));
        u.setActive(false);
        u.setEmailVerifiedAt(null);
        u.setCurrency(null);
        u.setDecimalPlaces(null);
        u.setErasedAt(LocalDateTime.now());
        /* Ningun token de esta cuenta vuelve a valer, ni aqui ni en budget. */
        u.revocarSesiones();
        u.getRoles().clear();
        usuarios.save(u);
        tokens.borrarDe(u.getId());
        auditoria.anonimizarActor(u.getId(), anonimo);
        limite.registrarExito(correoReal);

        eventos.publishEvent(new CambioAuditable(u.getId(), anonimo, "USER", u.getId(),
                AuditLog.Accion.ACCOUNT_ERASED, "La persona borró su cuenta desde la app"));
        log.info("Cuenta {} borrada (anonimizada) por su duena", u.getId());
        return new ResultDTO(true, "Tu cuenta y tus datos se borraron.", 0);
    }

    static String correoAnonimo(Long id) {
        return "cuenta-borrada-" + id + "@borrada.invalid";
    }
}
