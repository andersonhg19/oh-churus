package com.ohchurus.auth.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Un enlace de un solo uso: recuperar la contrasena o verificar el correo.
 *
 * Se guarda el SHA-256 del token, nunca el token: el token solo existe en el
 * correo que recibe la persona. Quien lea la base no puede usarlo.
 */
@Entity
@Table(name = "oc_auth_one_time_token")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TokenDeUnSoloUso {

    public enum Proposito { RESET_PASSWORD, VERIFY_EMAIL }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Proposito purpose;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
