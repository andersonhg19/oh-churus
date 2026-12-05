package com.ohchurus.auth.security;

import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;

/**
 * El secreto con el que se firman los JWT. No tiene valor por defecto (el
 * repositorio es publico: un secreto escrito aqui permitiria a cualquiera
 * firmar un token de administrador) y debe tener al menos 32 bytes, lo que pide
 * HMAC-SHA256. Si falta o es corto, el servicio NO arranca.
 */
@NoArgsConstructor
@Getter
@Component
public class SecParams {

    public static final int BYTES_MINIMOS = 32;

    @Value("${secret}")
    private String secret;

    @Value("${expired-time}")
    private Long expiredTime;

    @PostConstruct
    void comprobar() {
        comprobarSecreto(secret);
    }

    /** Falla con un mensaje claro si el secreto falta o es demasiado corto. */
    public static void comprobarSecreto(String secreto) {
        if (secreto == null || secreto.isBlank()) {
            throw new IllegalStateException("Falta la variable de entorno SECRET (secreto de los JWT)");
        }
        if (secreto.getBytes(StandardCharsets.UTF_8).length < BYTES_MINIMOS) {
            throw new IllegalStateException("SECRET debe tener al menos " + BYTES_MINIMOS + " bytes");
        }
    }
}
