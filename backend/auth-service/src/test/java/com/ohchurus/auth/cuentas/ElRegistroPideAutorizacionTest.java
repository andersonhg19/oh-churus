package com.ohchurus.auth.cuentas;

import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Ley 1581, art. 9: la autorizacion del tratamiento de datos es previa,
 * expresa e informada, y hay que poder probarla.
 */
@SpringBootTest
@DisplayName("Registrarse exige aceptar la politica de privacidad, y queda guardado cuando y cual")
class ElRegistroPideAutorizacionTest {

    @Autowired private WebApplicationContext contexto;
    @Autowired private UserRepository usuarios;

    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
        usuarios.deleteAll();
    }

    private String registrar(String extra) throws Exception {
        return mvc.perform(post("/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nueva\",\"email\":\"nueva@ohchurus.com\","
                                + "\"password\":\"ClaveNueva1\"" + extra + "}"))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("sin marcar la casilla no hay cuenta")
    void sinAutorizacionNoHayCuenta() throws Exception {
        assertThat(registrar("")).contains("\"correct\":false");
        assertThat(registrar(",\"aceptaPrivacidad\":false")).contains("\"correct\":false");
        assertThat(usuarios.findByEmailAndActiveTrue("nueva@ohchurus.com")).isEmpty();
    }

    @Test
    @DisplayName("con la casilla marcada se crea la cuenta con la fecha y la version aceptadas")
    void conAutorizacionQuedaLaPrueba() throws Exception {
        assertThat(registrar(",\"aceptaPrivacidad\":true")).contains("\"correct\":true");
        User nueva = usuarios.findByEmailAndActiveTrue("nueva@ohchurus.com").orElseThrow();
        assertThat(nueva.getPrivacyAcceptedAt()).isNotNull();
        assertThat(nueva.getPrivacyVersion()).isEqualTo("1.0");
        assertThat(nueva.getEmailVerifiedAt()).as("el correo aun no se ha verificado").isNull();
    }
}
