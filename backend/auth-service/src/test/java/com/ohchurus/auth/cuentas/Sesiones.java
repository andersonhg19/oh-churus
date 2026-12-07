package com.ohchurus.auth.cuentas;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;

import java.util.Date;

/** Tokens de sesion para las pruebas de cuentas (como los firma auth-service). */
final class Sesiones {

    private Sesiones() { }

    static String bearer(String secreto, Long userId, String correo) {
        return "Bearer " + JWT.create().withSubject(correo)
                .withClaim("userId", userId)
                .withExpiresAt(new Date(System.currentTimeMillis() + 3_600_000))
                .sign(Algorithm.HMAC256(secreto));
    }
}
