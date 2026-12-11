package com.ohchurus.auth.service.impl;

import com.ohchurus.auth.client.CorreoSaliente;
import com.ohchurus.auth.dto.output.ResultDTO;
import com.ohchurus.auth.entity.AuditLog;
import com.ohchurus.auth.entity.TokenDeUnSoloUso.Proposito;
import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.repository.UserRepository;
import com.ohchurus.auth.service.CambioAuditable;
import com.ohchurus.auth.util.SecurityUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Recuperar la contrasena y verificar el correo, por correo electronico.
 *
 * Si la instalacion no tiene SMTP (la de la familia hoy) las dos cosas quedan
 * apagadas y lo dicen: nada de "te enviamos un correo" que nunca sale.
 *
 * "Olvide mi contrasena" responde LO MISMO exista o no el correo: si no, la
 * pantalla serviria para averiguar quien tiene cuenta (como el login, que ya
 * responde igual en los dos casos).
 */
@Slf4j
@Service
@Transactional
public class RecuperacionDeCuentaService {

    static final Duration VALIDEZ_RECUPERAR = Duration.ofMinutes(30);
    static final Duration VALIDEZ_VERIFICAR = Duration.ofHours(48);
    /** No se manda otro correo del mismo tipo a la misma persona antes de esto. */
    static final Duration ESPERA_ENTRE_CORREOS = Duration.ofMinutes(2);

    static final String SIN_CORREO =
            "Esta instalación no tiene correo configurado. Pídele ayuda a quien administra la app.";
    static final String SI_EXISTE_TE_LLEGA =
            "Si ese correo tiene una cuenta, te llegará un enlace para crear una contraseña nueva. "
                    + "Revisa también la carpeta de spam.";
    static final String ENLACE_INVALIDO = "El enlace no es válido o ya venció. Pide uno nuevo.";

    private final UserRepository usuarios;
    private final TokensDeUnSoloUso tokens;
    private final CorreoSaliente correo;
    private final PasswordEncoder cifrador;
    private final ApplicationEventPublisher eventos;
    private final String urlPublica;

    public RecuperacionDeCuentaService(UserRepository usuarios,
                                       TokensDeUnSoloUso tokens,
                                       CorreoSaliente correo,
                                       PasswordEncoder cifrador,
                                       ApplicationEventPublisher eventos,
                                       @Value("${app.url-publica:}") String urlPublica) {
        this.usuarios = usuarios;
        this.tokens = tokens;
        this.correo = correo;
        this.cifrador = cifrador;
        this.eventos = eventos;
        this.urlPublica = urlPublica == null ? "" : urlPublica.trim().replaceAll("/+$", "");
    }

    public ResultDTO olvideMiClave(String email) {
        if (!correo.disponible()) {
            return new ResultDTO(false, SIN_CORREO, 503);
        }
        String buscado = email == null ? "" : email.trim();
        Optional<User> quien = usuarios.findByEmailAndActiveTrue(buscado);
        if (quien.isPresent()
                && !tokens.emitidoHaceMenosDe(quien.get().getId(), Proposito.RESET_PASSWORD, ESPERA_ENTRE_CORREOS)) {
            User u = quien.get();
            String token = tokens.emitir(u.getId(), Proposito.RESET_PASSWORD, VALIDEZ_RECUPERAR);
            enviarSinRomper(u.getEmail(), "Oh Churus: crea una contraseña nueva",
                    "Hola, " + u.getName() + ".\n\n"
                            + "Pediste crear una contraseña nueva en Oh Churus. Abre este enlace "
                            + "(vale 30 minutos y sirve una sola vez):\n\n"
                            + enlace("restablecer", token) + "\n\n"
                            + "Si la app te pide un código, copia este:\n" + token + "\n\n"
                            + "Si no fuiste tú, ignora este correo: tu contraseña sigue igual.");
        }
        return new ResultDTO(true, SI_EXISTE_TE_LLEGA, 0);
    }

    public ResultDTO restablecerClave(String token, String claveNueva) {
        Optional<Long> userId = tokens.canjear(token, Proposito.RESET_PASSWORD);
        if (userId.isEmpty()) {
            return new ResultDTO(false, ENLACE_INVALIDO, 400);
        }
        Optional<User> u = usuarios.findByIdAndActiveTrue(userId.get());
        if (u.isEmpty()) {
            return new ResultDTO(false, ENLACE_INVALIDO, 400);
        }
        User user = u.get();
        user.setPassword(cifrador.encode(claveNueva));
        /* Quien recupera la clave suele hacerlo porque la perdio o se la
           robaron: ninguna sesion abierta con la anterior sigue valiendo. */
        user.revocarSesiones();
        /* Si le llego el enlace a su correo, el correo es suyo. */
        if (user.getEmailVerifiedAt() == null) {
            user.setEmailVerifiedAt(LocalDateTime.now());
        }
        usuarios.save(user);
        eventos.publishEvent(new CambioAuditable(user.getId(), user.getEmail(), "USER", user.getId(),
                AuditLog.Accion.PASSWORD_RESET, "Contraseña nueva con enlace del correo"));
        return new ResultDTO(true, "Listo: ya puedes entrar con tu contraseña nueva.", 0);
    }

    /** Manda (o vuelve a mandar) el enlace para verificar el correo de quien llama. */
    public ResultDTO enviarVerificacion() {
        Long yo = SecurityUtils.getAuthenticatedUserId();
        Optional<User> u = yo == null ? Optional.empty() : usuarios.findByIdAndActiveTrue(yo);
        if (u.isEmpty()) {
            return new ResultDTO(false, "Usuario no encontrado", 103);
        }
        return enviarVerificacionA(u.get());
    }

    /** Lo usa tambien el registro, justo despues de crear la cuenta. */
    public ResultDTO enviarVerificacionA(User u) {
        if (!correo.disponible()) {
            return new ResultDTO(false, SIN_CORREO, 503);
        }
        if (u.getEmailVerifiedAt() != null) {
            return new ResultDTO(true, "Tu correo ya está verificado.", 0);
        }
        if (tokens.emitidoHaceMenosDe(u.getId(), Proposito.VERIFY_EMAIL, ESPERA_ENTRE_CORREOS)) {
            return new ResultDTO(false, "Ya te enviamos un correo hace un momento. Espera un par de minutos.", 429);
        }
        String token = tokens.emitir(u.getId(), Proposito.VERIFY_EMAIL, VALIDEZ_VERIFICAR);
        enviarSinRomper(u.getEmail(), "Oh Churus: confirma tu correo",
                "Hola, " + u.getName() + ".\n\n"
                        + "Confirma que este correo es tuyo abriendo este enlace (vale 48 horas):\n\n"
                        + enlace("verificar-correo", token) + "\n\n"
                        + "Si la app te pide un código, copia este:\n" + token + "\n\n"
                        + "Si no creaste una cuenta en Oh Churus, ignora este correo.");
        return new ResultDTO(true, "Te enviamos un enlace para confirmar tu correo.", 0);
    }

    /** Tras el registro: manda la verificacion si hay correo. Nunca falla hacia afuera. */
    public void enviarVerificacionAlCorreo(String email) {
        if (!correo.disponible() || email == null) return;
        try {
            usuarios.findByEmailAndActiveTrue(email.trim()).ifPresent(this::enviarVerificacionA);
        } catch (Exception e) {
            log.error("No se pudo enviar la verificacion tras el registro: {}", e.getMessage());
        }
    }

    public ResultDTO verificarCorreo(String token) {
        Optional<Long> userId = tokens.canjear(token, Proposito.VERIFY_EMAIL);
        Optional<User> u = userId.flatMap(usuarios::findByIdAndActiveTrue);
        if (u.isEmpty()) {
            return new ResultDTO(false, ENLACE_INVALIDO, 400);
        }
        User user = u.get();
        user.setEmailVerifiedAt(LocalDateTime.now());
        usuarios.save(user);
        eventos.publishEvent(new CambioAuditable(user.getId(), user.getEmail(), "USER", user.getId(),
                AuditLog.Accion.EMAIL_VERIFIED, "Correo verificado"));
        return new ResultDTO(true, "¡Gracias! Tu correo quedó verificado.", 0);
    }

    /** Sin URL publica configurada el correo lleva solo el codigo para pegar en la app. */
    private String enlace(String ruta, String token) {
        if (urlPublica.isEmpty()) return "(abre la app y pega el código de abajo)";
        return urlPublica + "/" + ruta + "?token=" + token;
    }

    /**
     * Un fallo del SMTP no cambia la respuesta (si no, "olvide mi clave"
     * diria que el correo existe justo cuando el envio falla); queda en el log.
     */
    private void enviarSinRomper(String para, String asunto, String texto) {
        try {
            correo.enviar(para, asunto, texto);
        } catch (Exception e) {
            log.error("No se pudo enviar el correo '{}': {}", asunto, e.getMessage());
        }
    }
}
