package com.ohchurus.gateway.seguridad;

import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * ============================================================================
 * CABECERAS DE SEGURIDAD EN TODO LO QUE SALE DEL GATEWAY
 * ============================================================================
 *
 * El gateway solo sirve JSON (y algun Excel de "exportar"): ninguna respuesta
 * suya es una pagina que el navegador deba pintar, ejecutar o meter en un
 * marco. Por eso la politica es la mas cerrada posible:
 *
 *  - Content-Security-Policy "default-src 'none'; frame-ancestors 'none'":
 *    si alguien consiguiera que una respuesta de la API se abriera como
 *    pagina, no cargaria nada ni se podria incrustar en otra web.
 *  - X-Frame-Options DENY: lo mismo para navegadores viejos.
 *  - X-Content-Type-Options nosniff: un JSON no se reinterpreta como script.
 *  - Referrer-Policy no-referrer.
 *
 * NO se pone Strict-Transport-Security: el HTTPS lo pone el proxy de delante
 * (Tailscale serve, Caddy) y es el quien debe decidir el HSTS; ponerlo aqui
 * afectaria a TODOS los puertos de ese nombre de maquina.
 *
 * Se escriben justo antes de enviar la respuesta (beforeCommit) para que ganen
 * a las que traiga el servicio de detras y no salgan repetidas. La pagina web
 * de la app lleva las suyas aparte (frontend/serve.json).
 */
@Component
public class CabecerasDeSeguridad implements WebFilter, Ordered {

    public static final Map<String, String> CABECERAS = Map.of(
            "Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
            "X-Frame-Options", "DENY",
            "X-Content-Type-Options", "nosniff",
            "Referrer-Policy", "no-referrer");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        exchange.getResponse().beforeCommit(() -> {
            HttpHeaders cabeceras = exchange.getResponse().getHeaders();
            CABECERAS.forEach(cabeceras::set);
            return Mono.empty();
        });
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
