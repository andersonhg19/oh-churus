package com.ohchurus.gateway.seguridad;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * plan-a-tope T1: antes el gateway dejaba llamar a la API a CUALQUIER origen
 * ("*") y con credenciales. Ahora solo a los de CORS_ORIGENES, y sin
 * credenciales (la app no usa cookies).
 */
@DisplayName("El CORS del gateway no abre la API a cualquier pagina")
class ElCorsNoAbreLaApiATodosTest {

    private static final String API = "http://localhost:8820/AUTH-SERVICE/oh-churus/v1/auth/login";

    private CorsWebFilter filtro(String origenes) {
        UrlBasedCorsConfigurationSource fuente = new UrlBasedCorsConfigurationSource();
        fuente.registerCorsConfiguration("/**", CorsDelGateway.configuracion(origenes));
        return new CorsWebFilter(fuente);
    }

    /** Hace la pregunta previa (preflight) del navegador y devuelve la respuesta. */
    private MockServerWebExchange preflight(CorsWebFilter filtro, String origen) {
        MockServerWebExchange intercambio = MockServerWebExchange.from(MockServerHttpRequest
                .options(API)
                .header(HttpHeaders.ORIGIN, origen)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type"));
        filtro.filter(intercambio, ex -> Mono.empty()).block();
        return intercambio;
    }

    @Test
    @DisplayName("una pagina cualquiera ya no recibe permiso")
    void unOrigenAjenoNoPasa() {
        MockServerWebExchange r = preflight(filtro(CorsDelGateway.POR_DEFECTO), "https://pagina-mala.example");

        assertThat(r.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(r.getResponse().getHeaders().getAccessControlAllowOrigin()).isNull();
    }

    @Test
    @DisplayName("el comodin de Tailscale no deja pasar dominios que solo se le parecen")
    void elComodinDeTailscaleEstaAnclado() {
        CorsWebFilter f = filtro(CorsDelGateway.POR_DEFECTO);

        for (String origen : new String[]{"https://pagina-mala-ts.net", "https://algo.ts.net.pagina-mala.example",
                "http://casa.ejemplo.ts.net", "http://localhost.pagina-mala.example"}) {
            MockServerWebExchange r = preflight(f, origen);
            assertThat(r.getResponse().getStatusCode())
                    .as("el origen %s no tenia que entrar", origen)
                    .isEqualTo(HttpStatus.FORBIDDEN);
        }
    }

    @Test
    @DisplayName("por defecto siguen entrando el desarrollo local y la web por Tailscale")
    void elValorPorDefectoNoRompeLoQueHay() {
        CorsWebFilter f = filtro(CorsDelGateway.POR_DEFECTO);

        for (String origen : new String[]{"http://localhost:8081", "http://localhost:3000",
                "http://127.0.0.1:19006", "https://casa.ejemplo.ts.net:7000"}) {
            MockServerWebExchange r = preflight(f, origen);
            assertThat(r.getResponse().getHeaders().getAccessControlAllowOrigin())
                    .as("el origen %s tenia que seguir entrando", origen)
                    .isEqualTo(origen);
        }
    }

    @Test
    @DisplayName("nunca se permiten credenciales (cookies): el token va en Authorization")
    void sinCredenciales() {
        MockServerWebExchange r = preflight(filtro(CorsDelGateway.POR_DEFECTO), "http://localhost:8081");

        assertThat(r.getResponse().getHeaders().getAccessControlAllowCredentials()).isFalse();
        assertThat(r.getResponse().getHeaders().getAccessControlAllowHeaders())
                .contains("authorization", "content-type");
    }

    @Test
    @DisplayName("con CORS_ORIGENES puesto, solo vale ese origen")
    void soloLaListaQueSeDa() {
        CorsWebFilter f = filtro(" https://app.ohchurus.example , ");

        assertThat(preflight(f, "https://app.ohchurus.example").getResponse().getHeaders()
                .getAccessControlAllowOrigin()).isEqualTo("https://app.ohchurus.example");
        assertThat(preflight(f, "http://localhost:8081").getResponse().getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("con CORS_ORIGENES vacio no entra ningun otro origen")
    void listaVacia() {
        assertThat(CorsDelGateway.lista("")).isEmpty();
        assertThat(preflight(filtro(""), "http://localhost:8081").getResponse().getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("la app nativa no manda Origin y no le afecta")
    void sinOrigenPasaDerecho() {
        MockServerWebExchange intercambio = MockServerWebExchange.from(
                MockServerHttpRequest.method(HttpMethod.POST, API));
        AtomicBoolean llego = new AtomicBoolean(false);

        filtro(CorsDelGateway.POR_DEFECTO).filter(intercambio, ex -> {
            llego.set(true);
            return Mono.empty();
        }).block();

        assertThat(llego).as("una peticion sin Origin tenia que llegar al servicio").isTrue();
    }
}
