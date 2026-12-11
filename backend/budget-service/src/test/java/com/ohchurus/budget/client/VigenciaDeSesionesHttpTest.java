package com.ohchurus.budget.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * plan-a-tope T2 en budget-service: un token que auth-service revoco (clave
 * cambiada o recuperada, cuenta borrada) deja de valer aqui tambien. Se simula
 * auth-service con un servidor HTTP minimo del JDK.
 */
@DisplayName("budget-service no acepta tokens que auth-service revoco")
class VigenciaDeSesionesHttpTest {

    private static final class RelojManual extends Clock {
        private Instant ahora = Instant.parse("2026-12-11T12:00:00Z");
        void avanzar(Duration d) { ahora = ahora.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    private HttpServer auth;
    private final AtomicInteger preguntas = new AtomicInteger();
    /** Lo que contesta auth-service: 200 = vigente, 401 = revocado, 500 = roto. */
    private final AtomicInteger estado = new AtomicInteger(200);
    private final AtomicReference<String> autorizacionRecibida = new AtomicReference<>();
    private RelojManual reloj;
    private VigenciaDeSesionesHttp vigencia;

    @BeforeEach
    void levantarAuth() throws IOException {
        auth = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        auth.createContext("/oh-churus/v1/auth/sesion", intercambio -> {
            preguntas.incrementAndGet();
            autorizacionRecibida.set(intercambio.getRequestHeaders().getFirst("Authorization"));
            int codigo = estado.get();
            /* 299: un 2xx con correct:false, algo que auth-service no deberia contestar. */
            byte[] cuerpo = (codigo == 200
                    ? "{\"correct\":true,\"message\":\"Sesión vigente\",\"errorCode\":0}"
                    : "{\"correct\":false,\"message\":\"Invalid or expired token\",\"errorCode\":" + codigo + "}")
                    .getBytes(StandardCharsets.UTF_8);
            intercambio.getResponseHeaders().add("Content-Type", "application/json");
            intercambio.sendResponseHeaders(codigo, cuerpo.length);
            try (OutputStream salida = intercambio.getResponseBody()) {
                salida.write(cuerpo);
            }
        });
        auth.start();
        reloj = new RelojManual();
        vigencia = new VigenciaDeSesionesHttp(
                "http://127.0.0.1:" + auth.getAddress().getPort() + "/oh-churus", true, reloj);
    }

    @AfterEach
    void apagarAuth() {
        auth.stop(0);
    }

    @Test
    @DisplayName("si auth-service dice que vale, vale; y le llega el mismo token")
    void vigente() {
        assertThat(vigencia.sigueVigente("token-a")).isTrue();
        assertThat(autorizacionRecibida.get()).isEqualTo("Bearer token-a");
    }

    @Test
    @DisplayName("si auth-service contesta 401, el token queda fuera")
    void revocado() {
        estado.set(401);

        assertThat(vigencia.sigueVigente("token-a")).isFalse();
    }

    @Test
    @DisplayName("no se pregunta en cada peticion: la respuesta se recuerda un minuto")
    void seRecuerda() {
        vigencia.sigueVigente("token-a");
        vigencia.sigueVigente("token-a");
        vigencia.sigueVigente("token-a");

        assertThat(preguntas.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("revocado durante ese minuto, a mas tardar al minuto deja de valer")
    void alMinutoSeEntera() {
        assertThat(vigencia.sigueVigente("token-a")).isTrue();
        estado.set(401);

        reloj.avanzar(Duration.ofSeconds(59));
        assertThat(vigencia.sigueVigente("token-a")).as("aun recordado").isTrue();

        reloj.avanzar(Duration.ofSeconds(1));
        assertThat(vigencia.sigueVigente("token-a")).isFalse();
    }

    @Test
    @DisplayName("cada token se juzga por separado")
    void porToken() {
        estado.set(401);
        assertThat(vigencia.sigueVigente("revocado")).isFalse();

        estado.set(200);
        assertThat(vigencia.sigueVigente("nuevo")).isTrue();
    }

    @Test
    @DisplayName("si auth-service falla, se deja pasar y no se le vuelve a preguntar en 10 segundos")
    void authRoto() {
        estado.set(500);

        assertThat(vigencia.sigueVigente("token-a")).isTrue();
        assertThat(vigencia.sigueVigente("token-b")).isTrue();
        assertThat(preguntas.get()).as("tras el fallo no se insiste").isEqualTo(1);

        reloj.avanzar(Duration.ofSeconds(10));
        estado.set(401);
        assertThat(vigencia.sigueVigente("token-a")).isFalse();
    }

    @Test
    @DisplayName("si auth-service no esta, se deja pasar (la firma y la caducidad ya se comprobaron)")
    void authCaido() {
        VigenciaDeSesionesHttp sinAuth = new VigenciaDeSesionesHttp("http://127.0.0.1:1/oh-churus", true, reloj);

        assertThat(sinAuth.sigueVigente("token-a")).isTrue();
    }

    @Test
    @DisplayName("apagado por configuracion, no pregunta nada")
    void apagado() {
        VigenciaDeSesionesHttp apagada = new VigenciaDeSesionesHttp(
                "http://127.0.0.1:" + auth.getAddress().getPort() + "/oh-churus", false, reloj);
        estado.set(401);

        assertThat(apagada.sigueVigente("token-a")).isTrue();
        assertThat(preguntas.get()).isZero();
    }

    @Test
    @DisplayName("sin token no hay nada que preguntar")
    void sinToken() {
        assertThat(vigencia.sigueVigente(null)).isTrue();
        assertThat(vigencia.sigueVigente("  ")).isTrue();
        assertThat(preguntas.get()).isZero();
    }

    @Test
    @DisplayName("un 403 de auth-service no es \"revocado\": se deja pasar")
    void otroError() {
        estado.set(403);

        assertThat(vigencia.sigueVigente("token-a")).isTrue();
    }

    @Test
    @DisplayName("una respuesta rara (2xx con correct:false) no revoca: se deja pasar")
    void respuestaRara() {
        estado.set(299);

        assertThat(vigencia.sigueVigente("token-a")).isTrue();
    }

    @Test
    @DisplayName("un token revocado se recuerda: no se vuelve a preguntar enseguida")
    void revocadoSeRecuerda() {
        estado.set(401);
        vigencia.sigueVigente("token-a");
        reloj.avanzar(Duration.ofMinutes(30));

        assertThat(vigencia.sigueVigente("token-a")).isFalse();
        assertThat(preguntas.get()).isEqualTo(1);
    }
}
