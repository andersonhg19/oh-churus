package com.ohchurus.budget.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Le pregunta a auth-service si el token sigue vigente (POST /v1/auth/sesion
 * con el MISMO token, como hace DirectorioDeUsuariosHttp: no hay secreto de
 * servicio a servicio, y auth solo contesta sobre el token de quien llama).
 *
 * NO SE PREGUNTA EN CADA PETICION. La respuesta se guarda en memoria por la
 * huella SHA-256 del token (nunca el token):
 *  - "vigente" durante VIGENTE_DURANTE (1 minuto): un token revocado deja de
 *    valer aqui, como mucho, un minuto despues de revocarlo;
 *  - "revocado" durante REVOCADO_DURANTE: un token revocado no vuelve a valer
 *    nunca, asi que no hace falta volver a preguntar pronto.
 *
 * SI AUTH-SERVICE NO CONTESTA, SE DEJA PASAR (y se dice en el log). Es una
 * decision: la firma y la caducidad ya se comprobaron aqui, y antes de este
 * cambio un token revocado valia siempre; cerrar la app entera porque auth se
 * esta reiniciando seria peor para la familia que el riesgo de esos segundos.
 * Para no colgar cada peticion esperando un timeout, tras un fallo no se
 * vuelve a preguntar durante ESPERA_SI_FALLA.
 *
 * Con app.sesiones.comprobar-revocacion=false no se pregunta nada (lo usan
 * las pruebas, que no levantan auth-service).
 */
@Slf4j
@Component
public class VigenciaDeSesionesHttp implements VigenciaDeSesiones {

    static final Duration VIGENTE_DURANTE = Duration.ofMinutes(1);
    static final Duration REVOCADO_DURANTE = Duration.ofHours(1);
    static final Duration ESPERA_SI_FALLA = Duration.ofSeconds(10);
    private static final int LIMPIAR_DESDE = 10_000;
    private static final String RUTA = "/v1/auth/sesion";

    private record Respuesta(boolean vigente, Instant hasta) { }

    private final RestClient cliente;
    private final boolean comprobar;
    private final Clock reloj;
    private final Map<String, Respuesta> recordadas = new ConcurrentHashMap<>();
    private volatile Instant authCaidoHasta = Instant.MIN;

    @Autowired
    public VigenciaDeSesionesHttp(@Value("${app.auth-service-url:http://auth-service:8821/oh-churus}") String urlDeAuth,
                                  @Value("${app.sesiones.comprobar-revocacion:true}") boolean comprobar) {
        this(urlDeAuth, comprobar, Clock.systemUTC());
    }

    VigenciaDeSesionesHttp(String urlDeAuth, boolean comprobar, Clock reloj) {
        /* Timeouts cortos: esto va delante de CADA peticion que no este en
           la memoria. */
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(1));
        fabrica.setReadTimeout(Duration.ofSeconds(2));
        this.cliente = RestClient.builder().baseUrl(urlDeAuth).requestFactory(fabrica).build();
        this.comprobar = comprobar;
        this.reloj = reloj;
    }

    @Override
    public boolean sigueVigente(String token) {
        if (!comprobar || token == null || token.isBlank()) return true;
        Instant ahora = reloj.instant();
        String huella = huella(token);

        Respuesta recordada = recordadas.get(huella);
        if (recordada != null && ahora.isBefore(recordada.hasta())) {
            return recordada.vigente();
        }
        if (ahora.isBefore(authCaidoHasta)) {
            return true;
        }

        Boolean vigente = preguntar(token);
        if (vigente == null) {
            authCaidoHasta = ahora.plus(ESPERA_SI_FALLA);
            return true;
        }
        if (recordadas.size() > LIMPIAR_DESDE) {
            recordadas.entrySet().removeIf(e -> !ahora.isBefore(e.getValue().hasta()));
        }
        recordadas.put(huella, new Respuesta(vigente,
                ahora.plus(vigente ? VIGENTE_DURANTE : REVOCADO_DURANTE)));
        return vigente;
    }

    /** true / false segun auth-service; null si no se pudo saber. */
    @SuppressWarnings("unchecked")
    private Boolean preguntar(String token) {
        try {
            Map<String, Object> respuesta = cliente.post()
                    .uri(RUTA)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of())
                    .retrieve()
                    .body(Map.class);
            if (respuesta != null && Boolean.TRUE.equals(respuesta.get("correct"))) {
                return true;
            }
            log.warn("auth-service contesto algo inesperado sobre la sesion: {}", respuesta);
            return null;
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.UNAUTHORIZED)) {
                return false;
            }
            log.warn("auth-service contesto {} sobre la sesion; se deja pasar", e.getStatusCode());
            return null;
        } catch (Exception e) {
            log.warn("No se pudo preguntar a auth-service por la sesion ({}); se deja pasar {} s",
                    e.getMessage(), ESPERA_SI_FALLA.toSeconds());
            return null;
        }
    }

    private static String huella(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("La JVM no trae SHA-256", e);
        }
    }
}
