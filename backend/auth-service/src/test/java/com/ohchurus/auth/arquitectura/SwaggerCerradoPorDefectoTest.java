package com.ohchurus.auth.arquitectura;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * plan-a-tope T5: Swagger UI y /v3/api-docs estaban abiertos sin token en los
 * dos servicios. Ahora se sirven solo con SWAGGER_HABILITADO=true; la spec
 * sigue commiteada en documentación/api (LaSpecPublicadaEstaAlDiaTest).
 *
 * Se lee el application.properties de PRODUCCION de cada servicio: las pruebas
 * usan el suyo (que deja springdoc encendido para generar la spec), asi que un
 * contexto de Spring no veria este valor por defecto.
 */
@DisplayName("Swagger y la spec en vivo estan cerrados por defecto")
class SwaggerCerradoPorDefectoTest {

    @Test
    @DisplayName("auth-service y budget-service los apagan salvo SWAGGER_HABILITADO=true")
    void cerradosEnLosDos() throws IOException {
        for (String servicio : new String[]{"auth-service", "budget-service"}) {
            String propiedades = Files.readString(raizDelBackend()
                    .resolve(servicio + "/src/main/resources/application.properties"), StandardCharsets.UTF_8);

            assertThat(propiedades)
                    .as(servicio + " tiene que cerrar la spec en vivo por defecto")
                    .contains("springdoc.api-docs.enabled=${SWAGGER_HABILITADO:false}")
                    .as(servicio + " tiene que cerrar Swagger UI por defecto")
                    .contains("springdoc.swagger-ui.enabled=${SWAGGER_HABILITADO:false}");
        }
    }

    private static Path raizDelBackend() {
        Path actual = Paths.get("").toAbsolutePath();
        for (Path candidato : Arrays.asList(actual, actual.getParent(), actual.resolve("backend"))) {
            if (candidato != null
                    && Files.isDirectory(candidato.resolve("auth-service/src"))
                    && Files.isDirectory(candidato.resolve("budget-service/src"))) {
                return candidato;
            }
        }
        throw new IllegalStateException("No encuentro la raiz del backend desde " + actual);
    }
}
