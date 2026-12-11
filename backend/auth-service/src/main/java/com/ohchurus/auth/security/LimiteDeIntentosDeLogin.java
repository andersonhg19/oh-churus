package com.ohchurus.auth.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Limite de intentos de login fallidos por correo (QA M7).
 *
 * Antes se podian probar 30 contrasenas en 3 segundos sin freno. Ahora, con
 * MAX_FALLOS fallos dentro de VENTANA, ese correo queda bloqueado hasta que el
 * fallo mas viejo salga de la ventana; un login correcto borra la cuenta.
 *
 * El contador es VentanaDeIntentos (en memoria; ver alli por que). El freno
 * POR IP del login, del registro y de "olvide mi contrasena" vive aparte, en
 * FrenoDeEntradaPublica, y usa la misma pieza.
 *
 * POR CORREO: alguien que sepa tu correo puede dejarte fuera unos minutos
 * fallando a proposito. Es un bloqueo corto y se acepta.
 *
 * El reloj se inyecta para poder probar la ventana sin dormir hilos.
 */
@Slf4j
@Component
public class LimiteDeIntentosDeLogin {

    static final int MAX_FALLOS = 5;
    static final Duration VENTANA = Duration.ofMinutes(5);

    private final VentanaDeIntentos fallosPorCorreo;

    @Autowired
    public LimiteDeIntentosDeLogin() {
        this(Clock.systemUTC());
    }

    public LimiteDeIntentosDeLogin(Clock reloj) {
        this.fallosPorCorreo = new VentanaDeIntentos(MAX_FALLOS, VENTANA, reloj);
    }

    /** ¿Ese correo ya agoto sus intentos dentro de la ventana? */
    public boolean estaBloqueado(String correo) {
        return fallosPorCorreo.estaAgotada(correo);
    }

    public void registrarFallo(String correo) {
        if (fallosPorCorreo.registrar(correo) == MAX_FALLOS) {
            log.warn("Login bloqueado temporalmente por {} fallos seguidos: {}", MAX_FALLOS, correo);
        }
    }

    public void registrarExito(String correo) {
        fallosPorCorreo.olvidar(correo);
    }
}
