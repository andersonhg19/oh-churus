package com.ohchurus.gateway.seguridad;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Lo que sale del gateway lleva cabeceras de seguridad")
class LasRespuestasLlevanCabecerasDeSeguridadTest {

    private final CabecerasDeSeguridad filtro = new CabecerasDeSeguridad();

    private HttpHeaders responder(String cabeceraDelServicio, String valorDelServicio) {
        MockServerWebExchange intercambio = MockServerWebExchange.from(
                MockServerHttpRequest.post("http://localhost:8820/BUDGET-SERVICE/oh-churus/v1/movements/all"));
        filtro.filter(intercambio, ex -> {
            /* Lo que hace el servicio de detras: escribir sus cabeceras y responder. */
            if (cabeceraDelServicio != null) {
                ex.getResponse().getHeaders().set(cabeceraDelServicio, valorDelServicio);
            }
            return ex.getResponse().setComplete();
        }).block();
        return intercambio.getResponse().getHeaders();
    }

    @Test
    @DisplayName("CSP cerrada, sin marcos, nosniff y sin Referer")
    void lasCuatro() {
        HttpHeaders h = responder(null, null);

        assertThat(h.getFirst("Content-Security-Policy"))
                .contains("default-src 'none'").contains("frame-ancestors 'none'");
        assertThat(h.getFirst("X-Frame-Options")).isEqualTo("DENY");
        assertThat(h.getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(h.getFirst("Referrer-Policy")).isEqualTo("no-referrer");
    }

    @Test
    @DisplayName("ganan a las del servicio y no salen repetidas")
    void noSeDuplican() {
        HttpHeaders h = responder("X-Frame-Options", "SAMEORIGIN");

        assertThat(h.get("X-Frame-Options")).containsExactly("DENY");
    }

    @Test
    @DisplayName("no pone HSTS: eso lo decide el proxy que pone el HTTPS")
    void sinHsts() {
        assertThat(responder(null, null).containsKey("Strict-Transport-Security")).isFalse();
    }
}
