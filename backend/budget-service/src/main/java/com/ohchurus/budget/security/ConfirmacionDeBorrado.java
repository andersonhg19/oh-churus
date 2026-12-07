package com.ohchurus.budget.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import org.springframework.stereotype.Component;

/**
 * Verifica el comprobante de que una persona confirmo, con su contrasena, que
 * quiere borrar su cuenta. Lo firma auth-service
 * (com.ohchurus.auth.security.ConfirmacionDeBorrado): si cambias uno, cambia
 * el otro.
 *
 * Sin esto, un token de sesion —que dura dias y vive en el telefono— bastaria
 * para borrarle a alguien todos sus datos. Se firma con una clave derivada del
 * secreto comun, asi que ni el comprobante sirve de sesion ni una sesion sirve
 * de comprobante. Dura dos minutos y tiene que ser de la MISMA persona del
 * token.
 */
@Component
public class ConfirmacionDeBorrado {

    public static final String PROPOSITO = "borrar-cuenta";
    public static final String EMISOR = "auth-service";

    private final SecParams secParams;

    public ConfirmacionDeBorrado(SecParams secParams) {
        this.secParams = secParams;
    }

    /** ¿Es un comprobante valido, vigente y de esta persona? */
    public boolean esValidaPara(String comprobante, Long userId) {
        if (comprobante == null || comprobante.isBlank() || userId == null) return false;
        try {
            DecodedJWT c = JWT.require(Algorithm.HMAC256(secParams.getSecret() + "|" + PROPOSITO))
                    .withIssuer(EMISOR)
                    .withAudience(PROPOSITO)
                    .build()
                    .verify(comprobante.trim());
            return userId.equals(c.getClaim("userId").asLong());
        } catch (Exception e) {
            return false;
        }
    }
}
