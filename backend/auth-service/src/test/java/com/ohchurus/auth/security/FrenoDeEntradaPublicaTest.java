package com.ohchurus.auth.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** plan-a-tope T4: el registro, el login y "olvide mi contrasena" sin freno por IP. */
@DisplayName("Freno a lo que se pide sin sesion")
class FrenoDeEntradaPublicaTest {

    private static final class RelojManual extends Clock {
        private Instant ahora = Instant.parse("2026-12-11T12:00:00Z");
        void avanzar(Duration d) { ahora = ahora.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    private RelojManual reloj;
    private FrenoDeEntradaPublica freno;

    @BeforeEach
    void preparar() {
        reloj = new RelojManual();
        /* 1 proxy, 3 logins fallidos por IP, 2 registros y 2 olvidos por IP, 2 por correo. */
        freno = new FrenoDeEntradaPublica(1, 3, 2, 2, 2, reloj);
    }

    @Nested
    @DisplayName("Registro")
    class Registro {

        @Test
        @DisplayName("una IP no crea cuentas en bucle: pasado el tope, frena")
        void porIp() {
            assertThat(freno.registroPermitido("10.0.0.1", "a@x.com")).isTrue();
            assertThat(freno.registroPermitido("10.0.0.1", "b@x.com")).isTrue();
            assertThat(freno.registroPermitido("10.0.0.1", "c@x.com")).isFalse();

            assertThat(freno.registroPermitido("10.0.0.2", "c@x.com"))
                    .as("otra IP no paga lo de la primera").isTrue();
        }

        @Test
        @DisplayName("un correo no se prueba sin fin aunque cambie la IP")
        void porCorreo() {
            assertThat(freno.registroPermitido("10.0.0.1", "ana@x.com")).isTrue();
            assertThat(freno.registroPermitido("10.0.0.2", "ANA@x.com ")).isTrue();
            assertThat(freno.registroPermitido("10.0.0.3", "ana@x.com")).isFalse();
        }

        @Test
        @DisplayName("pasada la hora vuelve a dejar, y esperar frenado no alarga el castigo")
        void seLibera() {
            freno.registroPermitido("10.0.0.1", "a@x.com");
            freno.registroPermitido("10.0.0.1", "b@x.com");
            for (int i = 0; i < 5; i++) {
                assertThat(freno.registroPermitido("10.0.0.1", "z" + i + "@x.com")).isFalse();
            }

            reloj.avanzar(Duration.ofHours(1));

            assertThat(freno.registroPermitido("10.0.0.1", "nuevo@x.com")).isTrue();
        }
    }

    @Nested
    @DisplayName("Login")
    class Login {

        @Test
        @DisplayName("solo cuentan los fallos; al llegar al tope la IP queda frenada 15 minutos")
        void fallosPorIp() {
            freno.loginFallido("10.0.0.1");
            freno.loginFallido("10.0.0.1");
            assertThat(freno.loginBloqueado("10.0.0.1")).isFalse();

            freno.loginFallido("10.0.0.1");
            assertThat(freno.loginBloqueado("10.0.0.1")).isTrue();
            assertThat(freno.loginBloqueado("10.0.0.9")).isFalse();

            reloj.avanzar(Duration.ofMinutes(15));
            assertThat(freno.loginBloqueado("10.0.0.1")).isFalse();
        }
    }

    @Nested
    @DisplayName("Olvide mi contrasena")
    class Olvido {

        @Test
        @DisplayName("frena por IP y por correo, exista o no la cuenta")
        void frena() {
            assertThat(freno.olvidoPermitido("10.0.0.1", "nadie@x.com")).isTrue();
            assertThat(freno.olvidoPermitido("10.0.0.1", "nadie@x.com")).isTrue();
            assertThat(freno.olvidoPermitido("10.0.0.1", "otro@x.com")).isFalse();
            assertThat(freno.olvidoPermitido("10.0.0.2", "nadie@x.com")).isFalse();
        }
    }

    @Nested
    @DisplayName("La IP del cliente")
    class Ip {

        private MockHttpServletRequest peticion(String remota, String reenviada) {
            MockHttpServletRequest p = new MockHttpServletRequest();
            p.setRemoteAddr(remota);
            if (reenviada != null) p.addHeader("X-Forwarded-For", reenviada);
            return p;
        }

        @Test
        @DisplayName("sin proxy delante, la direccion que llega")
        void directa() {
            assertThat(IpDelCliente.de(peticion("10.0.0.7", null), 1)).isEqualTo("10.0.0.7");
        }

        @Test
        @DisplayName("detras del gateway, la que vio el gateway (la ultima de X-Forwarded-For)")
        void trasElGateway() {
            assertThat(IpDelCliente.de(peticion("172.18.0.5", "100.64.0.10"), 1)).isEqualTo("100.64.0.10");
        }

        @Test
        @DisplayName("lo que invente el cliente en X-Forwarded-For no cuenta")
        void noSeFalsifica() {
            assertThat(IpDelCliente.de(peticion("172.18.0.5", "1.2.3.4, 100.64.0.10"), 1))
                    .isEqualTo("100.64.0.10");
        }

        @Test
        @DisplayName("con dos proxies de confianza se llega a la IP del telefono")
        void dosProxies() {
            assertThat(IpDelCliente.de(peticion("172.18.0.5", "1.2.3.4, 100.64.0.10, 172.18.0.1"), 2))
                    .isEqualTo("100.64.0.10");
        }

        @Test
        @DisplayName("si hay menos saltos que proxies declarados, se queda con el primero que hay")
        void menosSaltos() {
            assertThat(IpDelCliente.de(peticion("10.0.0.7", null), 3)).isEqualTo("10.0.0.7");
        }
    }
}
