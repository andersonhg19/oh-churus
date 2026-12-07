package com.ohchurus.auth.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import org.springframework.stereotype.Component;

import java.util.Date;

/**
 * El comprobante de que una persona CONFIRMO, con su contrasena, que quiere
 * borrar su cuenta. auth-service lo firma y budget-service lo exige antes de
 * borrar nada.
 *
 * Sin el, bastaria un token de sesion (que dura dias y vive en el telefono)
 * para borrarle a alguien todos sus datos financieros llamando directo a
 * budget. Con el, hace falta la contrasena.
 *
 * Se firma con una clave DERIVADA del secreto comun (secreto + PROPOSITO) y no
 * con el secreto tal cual: asi este comprobante no sirve como token de sesion
 * en ningun filtro, y un token de sesion no sirve como comprobante. Dura dos
 * minutos. budget-service tiene el gemelo que lo verifica
 * (com.ohchurus.budget.security.ConfirmacionDeBorrado): si cambias uno, cambia
 * el otro.
 */
@Component
public class ConfirmacionDeBorrado {

    public static final String PROPOSITO = "borrar-cuenta";
    public static final String EMISOR = "auth-service";
    public static final long VALIDEZ_MS = 120_000;

    private final SecParams secParams;

    public ConfirmacionDeBorrado(SecParams secParams) {
        this.secParams = secParams;
    }

    public String emitir(Long userId) {
        return JWT.create()
                .withIssuer(EMISOR)
                .withAudience(PROPOSITO)
                .withClaim("userId", userId)
                .withExpiresAt(new Date(System.currentTimeMillis() + VALIDEZ_MS))
                .sign(Algorithm.HMAC256(secParams.getSecret() + "|" + PROPOSITO));
    }
}
