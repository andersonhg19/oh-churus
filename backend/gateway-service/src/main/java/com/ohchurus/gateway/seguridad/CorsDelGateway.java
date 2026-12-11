package com.ohchurus.gateway.seguridad;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * ============================================================================
 * QUIEN PUEDE LLAMAR A LA API DESDE UN NAVEGADOR (CORS)
 * ============================================================================
 *
 * Antes: allowedOriginPatterns "*" con allowCredentials true, o sea, CUALQUIER
 * pagina web podia hablar con la API desde el navegador de quien la visitara,
 * y con credenciales (plan-a-tope T1).
 *
 * Ahora:
 *  - Solo los origenes de la lista CORS_ORIGENES (separados por comas). Admite
 *    patrones de Spring: "https://*.midominio.com", "http://localhost:[*]".
 *  - SIN credenciales. La app no usa cookies: el token va en la cabecera
 *    Authorization, que el navegador NUNCA anade solo. Con credenciales en
 *    false, aunque un origen se colara en la lista, el navegador no mandaria
 *    nada de la sesion por su cuenta.
 *  - La app nativa (Android/iOS) no manda cabecera Origin: CORS no le afecta.
 *
 * EL VALOR POR DEFECTO no rompe lo que hay hoy: el desarrollo local
 * (localhost / 127.0.0.1, cualquier puerto) y la web de la familia, que se
 * sirve por HTTPS desde un nombre *.ts.net de Tailscale en un puerto distinto
 * del de la API (otro origen). El nombre exacto de la maquina no va en el
 * repositorio (es publico): quien quiera cerrarlo mas pone el origen exacto en
 * CORS_ORIGENES en su .env. La instancia publica de las tiendas DEBE poner el
 * suyo (https://app.su-dominio) y nada mas.
 *
 * Si la web y la API llegan a servirse desde el MISMO origen (un proxy que
 * reparte /api), CORS_ORIGENES puede ir vacio: el navegador no pide permiso
 * para hablar con su propio origen.
 */
@Configuration
public class CorsDelGateway {

    public static final String POR_DEFECTO =
            "http://localhost:[*],http://127.0.0.1:[*],https://*.ts.net:[*]";

    @Bean
    CorsWebFilter corsWebFilter(@Value("${app.cors.origenes:" + POR_DEFECTO + "}") String origenes) {
        UrlBasedCorsConfigurationSource fuente = new UrlBasedCorsConfigurationSource();
        fuente.registerCorsConfiguration("/**", configuracion(origenes));
        return new CorsWebFilter(fuente);
    }

    /** La configuracion, aparte para poder probarla sin levantar el gateway. */
    public static CorsConfiguration configuracion(String origenes) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOriginPatterns(lista(origenes));
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(3600L);
        return cors;
    }

    static List<String> lista(String origenes) {
        if (origenes == null) return List.of();
        return Arrays.stream(origenes.split(","))
                .map(String::trim)
                .filter(o -> !o.isEmpty())
                .toList();
    }
}
