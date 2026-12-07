package com.ohchurus.auth.service.impl;

import com.ohchurus.auth.entity.TokenDeUnSoloUso;
import com.ohchurus.auth.entity.TokenDeUnSoloUso.Proposito;
import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.repository.TokenDeUnSoloUsoRepository;
import com.ohchurus.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Los enlaces de los correos (recuperar la contrasena, verificar el correo):
 * de un solo uso, con caducidad, para un solo proposito y guardados con hash.
 */
@SpringBootTest
@Transactional
@DisplayName("Tokens de un solo uso: se guardan con hash, caducan y sirven una vez")
class TokensDeUnSoloUsoTest {

    @Autowired private TokenDeUnSoloUsoRepository repo;
    @Autowired private UserRepository usuarios;

    private Long ana;

    @BeforeEach
    void preparar() {
        usuarios.deleteAll();
        ana = usuarios.save(User.builder().name("Ana").email("ana@ohchurus.com")
                .password("$2a$10$hashfalso").budgetStartDay(1).active(true).build()).getId();
    }

    private TokensDeUnSoloUso alMomento(String instante) {
        return new TokensDeUnSoloUso(repo, Clock.fixed(Instant.parse(instante), ZoneId.of("America/Bogota")));
    }

    @Test
    @DisplayName("en la base queda el SHA-256, nunca el token")
    void seGuardaLaHuella() {
        String token = alMomento("2026-12-01T15:00:00Z").emitir(ana, Proposito.RESET_PASSWORD, Duration.ofMinutes(30));
        assertThat(token).hasSizeGreaterThanOrEqualTo(40);
        TokenDeUnSoloUso guardado = repo.findAll().get(0);
        assertThat(guardado.getTokenHash()).isNotEqualTo(token).hasSize(64)
                .isEqualTo(TokensDeUnSoloUso.huella(token));
    }

    @Test
    @DisplayName("sirve una sola vez")
    void unaSolaVez() {
        TokensDeUnSoloUso tokens = alMomento("2026-12-01T15:00:00Z");
        String token = tokens.emitir(ana, Proposito.RESET_PASSWORD, Duration.ofMinutes(30));
        assertThat(tokens.canjear(token, Proposito.RESET_PASSWORD)).contains(ana);
        assertThat(tokens.canjear(token, Proposito.RESET_PASSWORD)).isEmpty();
    }

    @Test
    @DisplayName("vencido no sirve, ni un segundo despues")
    void caduca() {
        String token = alMomento("2026-12-01T15:00:00Z").emitir(ana, Proposito.RESET_PASSWORD, Duration.ofMinutes(30));
        assertThat(alMomento("2026-12-01T15:30:00Z").canjear(token, Proposito.RESET_PASSWORD)).isEmpty();
        assertThat(alMomento("2026-12-01T15:29:59Z").canjear(token, Proposito.RESET_PASSWORD)).contains(ana);
    }

    @Test
    @DisplayName("el de verificar el correo no sirve para cambiar la contrasena")
    void unSoloProposito() {
        TokensDeUnSoloUso tokens = alMomento("2026-12-01T15:00:00Z");
        String token = tokens.emitir(ana, Proposito.VERIFY_EMAIL, Duration.ofHours(48));
        assertThat(tokens.canjear(token, Proposito.RESET_PASSWORD)).isEmpty();
        assertThat(tokens.canjear(token, Proposito.VERIFY_EMAIL)).contains(ana);
    }

    @Test
    @DisplayName("usar un enlace deja sin valor los anteriores del mismo tipo")
    void usarUnoGastaLosDemas() {
        TokensDeUnSoloUso tokens = alMomento("2026-12-01T15:00:00Z");
        String viejo = tokens.emitir(ana, Proposito.RESET_PASSWORD, Duration.ofMinutes(30));
        String nuevo = tokens.emitir(ana, Proposito.RESET_PASSWORD, Duration.ofMinutes(30));
        assertThat(tokens.canjear(nuevo, Proposito.RESET_PASSWORD)).contains(ana);
        assertThat(tokens.canjear(viejo, Proposito.RESET_PASSWORD)).isEmpty();
    }

    @Test
    @DisplayName("un token inventado, vacio o nulo no sirve")
    void inventadoNoSirve() {
        TokensDeUnSoloUso tokens = alMomento("2026-12-01T15:00:00Z");
        assertThat(tokens.canjear("inventado", Proposito.RESET_PASSWORD)).isEmpty();
        assertThat(tokens.canjear("  ", Proposito.RESET_PASSWORD)).isEmpty();
        assertThat(tokens.canjear(null, Proposito.RESET_PASSWORD)).isEmpty();
    }

    @Test
    @DisplayName("sabe si ya se emitio uno hace poco (para no mandar diez correos seguidos)")
    void frenaLosCorreosSeguidos() {
        alMomento("2026-12-01T15:00:00Z").emitir(ana, Proposito.VERIFY_EMAIL, Duration.ofHours(48));
        assertThat(alMomento("2026-12-01T15:01:00Z").emitidoHaceMenosDe(ana, Proposito.VERIFY_EMAIL, Duration.ofMinutes(2))).isTrue();
        assertThat(alMomento("2026-12-01T15:03:00Z").emitidoHaceMenosDe(ana, Proposito.VERIFY_EMAIL, Duration.ofMinutes(2))).isFalse();
        assertThat(alMomento("2026-12-01T15:01:00Z").emitidoHaceMenosDe(ana, Proposito.RESET_PASSWORD, Duration.ofMinutes(2))).isFalse();
    }
}
