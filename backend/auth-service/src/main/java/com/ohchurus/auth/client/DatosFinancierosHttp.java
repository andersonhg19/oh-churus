package com.ohchurus.auth.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/**
 * budget-service sobre HTTP, directo al contenedor (sin gateway ni Eureka),
 * como hace budget con auth en DirectorioDeUsuariosHttp. Se reenvia el token
 * de la persona y, aparte, el comprobante de que confirmo con su contrasena.
 */
@Slf4j
@Component
public class DatosFinancierosHttp implements DatosFinancieros {

    private static final String RUTA = "/v1/account/erase";

    private final RestClient cliente;

    public DatosFinancierosHttp(@Value("${app.budget-service-url:http://budget-service:8823/oh-churus}")
                                String urlDeBudget) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(3));
        /* Borrar puede tardar algo mas que una lectura: son varias tablas. */
        fabrica.setReadTimeout(Duration.ofSeconds(30));
        this.cliente = RestClient.builder().baseUrl(urlDeBudget).requestFactory(fabrica).build();
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean borrarDatosDe(String autorizacion, String confirmacion) {
        if (autorizacion == null || confirmacion == null) return false;
        try {
            Map<String, Object> respuesta = cliente.post()
                    .uri(RUTA)
                    .header(HttpHeaders.AUTHORIZATION, autorizacion)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("confirmacion", confirmacion))
                    .retrieve()
                    .body(Map.class);
            return respuesta != null && Boolean.TRUE.equals(respuesta.get("correct"));
        } catch (Exception e) {
            log.error("budget-service no pudo borrar los datos: {}", e.getMessage());
            return false;
        }
    }
}
