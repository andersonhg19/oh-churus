package com.ohchurus.auth.service.impl;

import com.ohchurus.auth.entity.TokenDeUnSoloUso;
import com.ohchurus.auth.entity.TokenDeUnSoloUso.Proposito;
import com.ohchurus.auth.repository.TokenDeUnSoloUsoRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Emite y canjea tokens de un solo uso.
 *
 * Reglas (todas con prueba en TokensDeUnSoloUsoTest):
 *  - 32 bytes aleatorios de SecureRandom, en base64 de URL: no se adivinan.
 *  - Se guarda el SHA-256, no el token.
 *  - Caducan; un token caducado o ya usado no sirve.
 *  - Sirven para UN proposito: el de verificar el correo no cambia la clave.
 *  - Canjear uno gasta tambien los demas del mismo proposito de esa persona.
 */
@Component
public class TokensDeUnSoloUso {

    private static final SecureRandom AZAR = new SecureRandom();

    private final TokenDeUnSoloUsoRepository repo;
    private final Clock reloj;

    @Autowired
    public TokensDeUnSoloUso(TokenDeUnSoloUsoRepository repo) {
        this(repo, Clock.systemDefaultZone());
    }

    TokensDeUnSoloUso(TokenDeUnSoloUsoRepository repo, Clock reloj) {
        this.repo = repo;
        this.reloj = reloj;
    }

    /** Crea un token y devuelve el valor en claro (lo unico que sale de aqui es lo que va en el correo). */
    public String emitir(Long userId, Proposito proposito, Duration validez) {
        byte[] bytes = new byte[32];
        AZAR.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        LocalDateTime ahora = LocalDateTime.now(reloj);
        repo.save(TokenDeUnSoloUso.builder()
                .userId(userId)
                .purpose(proposito)
                .tokenHash(huella(token))
                .createdAt(ahora)
                .expiresAt(ahora.plus(validez))
                .build());
        return token;
    }

    /**
     * Canjea el token: si es valido para ese proposito devuelve el id de la
     * persona y lo deja gastado (a el y a los demas de ese proposito).
     */
    public Optional<Long> canjear(String token, Proposito proposito) {
        if (token == null || token.isBlank()) return Optional.empty();
        Optional<TokenDeUnSoloUso> guardado = repo.findByTokenHash(huella(token.trim()));
        if (guardado.isEmpty()) return Optional.empty();
        TokenDeUnSoloUso t = guardado.get();
        LocalDateTime ahora = LocalDateTime.now(reloj);
        if (t.getPurpose() != proposito || t.getUsedAt() != null || !ahora.isBefore(t.getExpiresAt())) {
            return Optional.empty();
        }
        t.setUsedAt(ahora);
        repo.save(t);
        repo.gastarTodos(t.getUserId(), proposito, ahora);
        return Optional.of(t.getUserId());
    }

    /** ¿Se emitio uno para esa persona hace menos de "espera"? Frena el envio repetido de correos. */
    public boolean emitidoHaceMenosDe(Long userId, Proposito proposito, Duration espera) {
        LocalDateTime limite = LocalDateTime.now(reloj).minus(espera);
        return repo.findFirstByUserIdAndPurposeOrderByCreatedAtDesc(userId, proposito)
                .map(t -> t.getCreatedAt().isAfter(limite))
                .orElse(false);
    }

    static String huella(String token) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
