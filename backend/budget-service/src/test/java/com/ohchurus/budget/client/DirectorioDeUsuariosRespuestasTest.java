package com.ohchurus.budget.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lo que auth-service conteste, el directorio solo devuelve un id cuando el
 * correo coincide EXACTO. El filtro de auth-service es un LIKE: "ana@" tambien
 * trae a "ana@otro.com", y meter a esa persona en el hogar seria abrirle las
 * finanzas de la familia a un desconocido.
 *
 * Se levanta un servidor HTTP de verdad (el de la JDK) que contesta lo que cada
 * prueba quiere, para recorrer las respuestas raras sin depender de auth.
 */
@DisplayName("El directorio solo acepta el correo exacto, conteste lo que conteste auth-service")
class DirectorioDeUsuariosRespuestasTest {

    private HttpServer servidor;
    private final AtomicReference<String> respuesta = new AtomicReference<>("{}");
    private final AtomicReference<String> tokenRecibido = new AtomicReference<>();
    private DirectorioDeUsuariosHttp directorio;

    @BeforeEach
    void levantar() throws Exception {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/oh-churus/v1/users/all", intercambio -> {
            tokenRecibido.set(intercambio.getRequestHeaders().getFirst("Authorization"));
            byte[] cuerpo = respuesta.get().getBytes(StandardCharsets.UTF_8);
            intercambio.getResponseHeaders().add("Content-Type", "application/json");
            intercambio.sendResponseHeaders(200, cuerpo.length);
            try (OutputStream salida = intercambio.getResponseBody()) {
                salida.write(cuerpo);
            }
        });
        servidor.start();
        directorio = new DirectorioDeUsuariosHttp(
                "http://127.0.0.1:" + servidor.getAddress().getPort() + "/oh-churus");

        MockHttpServletRequest peticion = new MockHttpServletRequest();
        peticion.addHeader("Authorization", "Bearer de-quien-invita");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(peticion));
    }

    @AfterEach
    void bajar() {
        servidor.stop(0);
        RequestContextHolder.resetRequestAttributes();
    }

    private Long buscar(String json, String correo) {
        respuesta.set(json);
        return directorio.idPorCorreo(correo);
    }

    @Test
    @DisplayName("el correo exacto devuelve su id, sin importar mayusculas ni espacios, y reenvia el token de quien invita")
    void correoExacto() {
        Long id = buscar("{\"object\":{\"list\":["
                + "{\"id\":7,\"email\":\"ana@otro.com\"},"
                + "{\"id\":9,\"email\":\"Ana@Casa.com\"}]}}", "  ana@casa.com ");

        assertThat(id).isEqualTo(9L);
        assertThat(tokenRecibido.get()).isEqualTo("Bearer de-quien-invita");
    }

    @Test
    @DisplayName("si el LIKE solo trae parecidos, no se devuelve a nadie")
    void soloParecidos() {
        assertThat(buscar("{\"object\":{\"list\":[{\"id\":7,\"email\":\"ana@otro.com\"}]}}",
                "ana@casa.com")).isNull();
    }

    @Test
    @DisplayName("filas raras (sin correo, id que no es numero, algo que no es un objeto) se saltan")
    void filasRaras() {
        assertThat(buscar("{\"object\":{\"list\":["
                + "\"texto suelto\","
                + "{\"id\":3},"
                + "{\"id\":\"cuatro\",\"email\":\"ana@casa.com\"}]}}", "ana@casa.com")).isNull();
    }

    @Test
    @DisplayName("una respuesta sin la forma esperada no devuelve a nadie")
    void respuestaSinForma() {
        assertThat(buscar("{}", "ana@casa.com")).isNull();
        assertThat(buscar("{\"object\":\"no soy un objeto\"}", "ana@casa.com")).isNull();
        assertThat(buscar("{\"object\":{\"list\":\"no soy una lista\"}}", "ana@casa.com")).isNull();
    }

    @Test
    @DisplayName("fuera de una peticion web no hay token que reenviar: no se pregunta")
    void fueraDeUnaPeticion() {
        RequestContextHolder.resetRequestAttributes();

        assertThat(buscar("{\"object\":{\"list\":[{\"id\":9,\"email\":\"ana@casa.com\"}]}}",
                "ana@casa.com")).isNull();
        assertThat(tokenRecibido.get()).isNull();
    }
}
