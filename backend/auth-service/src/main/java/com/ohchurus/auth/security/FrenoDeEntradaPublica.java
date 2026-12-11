package com.ohchurus.auth.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Freno a lo que se puede pedir SIN sesion: entrar, registrarse y "olvide mi
 * contrasena" (plan-a-tope T4).
 *
 * Antes solo existia el limite de logins fallidos por correo
 * (LimiteDeIntentosDeLogin, que sigue igual). Faltaba:
 *  - POR IP: alguien que prueba una clave contra muchos correos no choca con
 *    el limite por correo; y nada frenaba crear cuentas en bucle ni pedir
 *    correos de recuperacion sin parar (cada uno es un correo que sale con
 *    nuestro remitente).
 *  - POR CORREO en el registro y en "olvide": el registro dice "ese correo no
 *    esta disponible", asi que sin freno serviria para averiguar quien tiene
 *    cuenta probando correos.
 *
 * Todos los contadores son VentanaDeIntentos (en memoria, ventana deslizante).
 * Los topes se cambian por variables de entorno sin tocar codigo; los valores
 * por defecto dejan holgura de sobra para una familia y frenan un bucle.
 *
 * Lo que se cuenta:
 *  - login: solo los FALLOS por IP (entrar bien no gasta nada);
 *  - registro y "olvide": cada intento, por IP y por correo.
 */
@Slf4j
@Component
public class FrenoDeEntradaPublica {

    private final int proxiesDeConfianza;
    private final VentanaDeIntentos loginsFallidosPorIp;
    private final VentanaDeIntentos registrosPorIp;
    private final VentanaDeIntentos registrosPorCorreo;
    private final VentanaDeIntentos olvidosPorIp;
    private final VentanaDeIntentos olvidosPorCorreo;

    @Autowired
    public FrenoDeEntradaPublica(
            @Value("${app.freno.proxies-de-confianza:1}") int proxiesDeConfianza,
            @Value("${app.freno.logins-fallidos-por-ip:30}") int loginsFallidosPorIp,
            @Value("${app.freno.registros-por-ip:10}") int registrosPorIp,
            @Value("${app.freno.olvidos-por-ip:10}") int olvidosPorIp,
            @Value("${app.freno.por-correo:5}") int porCorreo) {
        this(proxiesDeConfianza, loginsFallidosPorIp, registrosPorIp, olvidosPorIp, porCorreo, Clock.systemUTC());
    }

    public FrenoDeEntradaPublica(int proxiesDeConfianza, int loginsFallidosPorIp, int registrosPorIp,
                                 int olvidosPorIp, int porCorreo, Clock reloj) {
        this.proxiesDeConfianza = proxiesDeConfianza;
        this.loginsFallidosPorIp = new VentanaDeIntentos(loginsFallidosPorIp, Duration.ofMinutes(15), reloj);
        this.registrosPorIp = new VentanaDeIntentos(registrosPorIp, Duration.ofHours(1), reloj);
        this.registrosPorCorreo = new VentanaDeIntentos(porCorreo, Duration.ofHours(1), reloj);
        this.olvidosPorIp = new VentanaDeIntentos(olvidosPorIp, Duration.ofHours(1), reloj);
        this.olvidosPorCorreo = new VentanaDeIntentos(porCorreo, Duration.ofHours(1), reloj);
    }

    public int proxiesDeConfianza() {
        return proxiesDeConfianza;
    }

    // --- login -------------------------------------------------------------

    /** ¿Esa IP ya fallo demasiados logins? Se mira ANTES de comprobar la clave. */
    public boolean loginBloqueado(String ip) {
        return loginsFallidosPorIp.estaAgotada(ip);
    }

    public void loginFallido(String ip) {
        if (loginsFallidosPorIp.registrar(ip) == loginsFallidosPorIp.maximo()) {
            log.warn("Logins frenados para la IP {}: {} fallos en 15 minutos", ip, loginsFallidosPorIp.maximo());
        }
    }

    // --- registro y "olvide mi contrasena" ---------------------------------

    /**
     * Anota un intento de registro y dice si se deja pasar. Si ya estaba
     * agotado NO suma, para que esperar la ventana baste para volver.
     */
    public boolean registroPermitido(String ip, String correo) {
        return permitir(registrosPorIp, ip, registrosPorCorreo, correo, "Registros");
    }

    public boolean olvidoPermitido(String ip, String correo) {
        return permitir(olvidosPorIp, ip, olvidosPorCorreo, correo, "Correos de recuperacion");
    }

    private boolean permitir(VentanaDeIntentos porIp, String ip,
                             VentanaDeIntentos porCorreo, String correo, String que) {
        if (porIp.estaAgotada(ip) || porCorreo.estaAgotada(correo)) {
            log.warn("{} frenados: ip={} correo={}", que, ip, correo);
            return false;
        }
        porIp.registrar(ip);
        porCorreo.registrar(correo);
        return true;
    }
}
