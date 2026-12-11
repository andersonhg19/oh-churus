package com.ohchurus.auth.cuentas;

import com.ohchurus.auth.client.DatosFinancieros;
import com.ohchurus.auth.entity.TokenDeUnSoloUso.Proposito;
import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.repository.UserRepository;
import com.ohchurus.auth.service.impl.TokensDeUnSoloUso;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * plan-a-tope T2: un JWT valia 10 dias pasara lo que pasara. Ahora cambiar o
 * recuperar la contrasena y borrar o desactivar la cuenta anulan los tokens ya
 * emitidos (oc_auth_user.token_version, V11), con la seguridad real puesta.
 */
@SpringBootTest
@DisplayName("Las sesiones se revocan al cambiar la contrasena y al borrar la cuenta")
class LasSesionesSeRevocanTest {

    @Autowired private WebApplicationContext contexto;
    @Autowired private UserRepository usuarios;
    @Autowired private PasswordEncoder cifrador;
    @Autowired private TokensDeUnSoloUso tokensDeUnSoloUso;
    @Autowired private ObjectMapper json;
    @Value("${secret}") private String secreto;
    @MockBean private DatosFinancieros datosFinancieros;

    private MockMvc mvc;
    private User carla;

    @BeforeEach
    void preparar() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
        usuarios.deleteAll();
        carla = usuarios.save(User.builder().name("Carla").email("carla@ohchurus.com")
                .password(cifrador.encode("ClaveDeCarla1")).budgetStartDay(1).active(true).build());
    }

    private String entrar(String clave) throws Exception {
        String r = mvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"carla@ohchurus.com\",\"password\":\"" + clave + "\"}"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(r).as("no pudo entrar con " + clave).contains("\"correct\":true");
        return "Bearer " + json.readTree(r).path("object").path("token").asText();
    }

    private int preguntarSesion(String bearer) throws Exception {
        return mvc.perform(post("/v1/auth/sesion").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse().getStatus();
    }

    private String cambiarClave(String bearer, String actual, String nueva) throws Exception {
        return mvc.perform(post("/v1/users/save").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":" + carla.getId() + ",\"name\":\"Carla\",\"email\":\"carla@ohchurus.com\","
                                + "\"password\":\"" + nueva + "\",\"currentPassword\":\"" + actual + "\"}"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("una sesion recien abierta sigue vigente")
    void sesionVigente() throws Exception {
        assertThat(preguntarSesion(entrar("ClaveDeCarla1"))).isEqualTo(200);
    }

    @Test
    @DisplayName("al cambiar la contrasena, los tokens de antes dejan de valer (en todos los telefonos)")
    void cambiarLaClaveRevoca() throws Exception {
        String telefono = entrar("ClaveDeCarla1");
        String computador = entrar("ClaveDeCarla1");

        assertThat(cambiarClave(telefono, "ClaveDeCarla1", "ClaveNueva22")).contains("\"correct\":true");

        assertThat(preguntarSesion(telefono)).isEqualTo(401);
        assertThat(preguntarSesion(computador)).isEqualTo(401);
        assertThat(preguntarSesion(entrar("ClaveNueva22")))
                .as("con la clave nueva se vuelve a entrar normal").isEqualTo(200);
    }

    @Test
    @DisplayName("cambiar el nombre sin tocar la contrasena no cierra ninguna sesion")
    void cambiarOtraCosaNoRevoca() throws Exception {
        String sesion = entrar("ClaveDeCarla1");

        String r = mvc.perform(post("/v1/users/save").header("Authorization", sesion)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":" + carla.getId() + ",\"name\":\"Carla M\",\"email\":\"carla@ohchurus.com\"}"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(r).contains("\"correct\":true");
        assertThat(preguntarSesion(sesion)).isEqualTo(200);
    }

    @Test
    @DisplayName("al recuperar la contrasena por correo, la sesion robada deja de valer")
    void recuperarLaClaveRevoca() throws Exception {
        String robada = entrar("ClaveDeCarla1");
        String enlace = tokensDeUnSoloUso.emitir(carla.getId(), Proposito.RESET_PASSWORD, Duration.ofMinutes(30));

        String r = mvc.perform(post("/v1/auth/password/reset").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + enlace + "\",\"password\":\"Recuperada33\"}"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(r).contains("\"correct\":true");
        assertThat(preguntarSesion(robada)).isEqualTo(401);
    }

    @Test
    @DisplayName("al borrar la cuenta, su token ya no abre nada")
    void borrarLaCuentaRevoca() throws Exception {
        when(datosFinancieros.borrarDatosDe(anyString(), anyString())).thenReturn(true);
        String sesion = entrar("ClaveDeCarla1");

        String r = mvc.perform(post("/v1/users/delete-account").header("Authorization", sesion)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"ClaveDeCarla1\",\"confirmacion\":\"BORRAR\"}"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(r).contains("\"correct\":true");
        assertThat(preguntarSesion(sesion)).isEqualTo(401);
        assertThat(usuarios.findById(carla.getId()).orElseThrow().getTokenVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("una cuenta desactivada no sigue entrando con el token que tenia")
    void desactivadaNoEntra() throws Exception {
        String sesion = entrar("ClaveDeCarla1");
        User u = usuarios.findById(carla.getId()).orElseThrow();
        u.setActive(false);
        usuarios.save(u);

        assertThat(preguntarSesion(sesion)).isEqualTo(401);
    }

    @Test
    @DisplayName("los tokens de antes de este cambio (sin \"ver\") siguen valiendo: nadie sale al desplegar")
    void tokensViejosSiguen() throws Exception {
        assertThat(preguntarSesion(Sesiones.bearer(secreto, carla.getId(), carla.getEmail()))).isEqualTo(200);
    }

    @Test
    @DisplayName("un token viejo sin \"ver\" tambien cae tras el primer cambio de contrasena")
    void tokensViejosCaenAlCambiar() throws Exception {
        String vieja = Sesiones.bearer(secreto, carla.getId(), carla.getEmail());

        assertThat(cambiarClave(entrar("ClaveDeCarla1"), "ClaveDeCarla1", "ClaveNueva22")).contains("\"correct\":true");

        assertThat(preguntarSesion(vieja)).isEqualTo(401);
    }
}
