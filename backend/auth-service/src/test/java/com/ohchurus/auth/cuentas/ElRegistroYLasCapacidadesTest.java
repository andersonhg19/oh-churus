package com.ohchurus.auth.cuentas;

import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Lo que trae una instalacion SIN configurar nada, que es la de la familia:
 * registro cerrado, sin correo y sin borrar la cuenta desde la app.
 *
 * Las propiedades se fijan aqui a mano porque application.properties de las
 * pruebas abre el registro (casi todas las pruebas se dan de alta).
 */
@SpringBootTest(properties = {"app.registro.abierto=false", "app.cuenta.borrado-habilitado=false"})
@DisplayName("Por defecto la instalacion queda cerrada: sin registro, sin correo y sin borrar la cuenta")
class ElRegistroYLasCapacidadesTest {

    @Autowired private WebApplicationContext contexto;
    @Autowired private UserRepository usuarios;
    @Autowired private PasswordEncoder cifrador;
    @Value("${secret}") private String secreto;

    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
        usuarios.deleteAll();
    }

    private String llamar(String ruta, String cuerpo, String token) throws Exception {
        var peticion = post(ruta).contentType(MediaType.APPLICATION_JSON).content(cuerpo);
        if (token != null) peticion = peticion.header("Authorization", token);
        return mvc.perform(peticion).andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("la app pregunta sin sesion y le dicen que todo esta cerrado")
    void lasCapacidadesDicenQueEstaCerrado() throws Exception {
        String r = llamar("/v1/auth/capacidades", "{}", null);
        assertThat(r).contains("\"registroAbierto\":false")
                .contains("\"correoDisponible\":false")
                .contains("\"borrarCuentaHabilitado\":false")
                .contains("\"versionPrivacidad\":\"1.0\"");
    }

    @Test
    @DisplayName("con el registro cerrado, darse de alta no crea ninguna cuenta")
    void elRegistroCerradoNoCreaNada() throws Exception {
        String r = llamar("/v1/auth/register",
                "{\"name\":\"Nueva\",\"email\":\"nueva@ohchurus.com\",\"password\":\"ClaveNueva1\","
                        + "\"aceptaPrivacidad\":true}", null);
        assertThat(r).contains("\"correct\":false").contains("\"errorCode\":403");
        assertThat(usuarios.findByEmailAndActiveTrue("nueva@ohchurus.com")).isEmpty();
    }

    @Test
    @DisplayName("sin SMTP, olvidar la contrasena dice que no hay correo en vez de fingir que lo envio")
    void sinSmtpNoSeFingeElCorreo() throws Exception {
        String r = llamar("/v1/auth/password/forgot", "{\"email\":\"alguien@ohchurus.com\"}", null);
        assertThat(r).contains("\"correct\":false").contains("\"errorCode\":503");
    }

    @Test
    @DisplayName("con el borrado apagado, ni con la contrasena correcta se borra la cuenta")
    void elBorradoApagadoNoBorra() throws Exception {
        User ana = usuarios.save(User.builder().name("Ana").email("ana@ohchurus.com")
                .password(cifrador.encode("ClaveDeAna1")).budgetStartDay(1).active(true).build());
        String r = llamar("/v1/users/delete-account",
                "{\"password\":\"ClaveDeAna1\",\"confirmacion\":\"BORRAR\"}",
                Sesiones.bearer(secreto, ana.getId(), ana.getEmail()));
        assertThat(r).contains("\"correct\":false").contains("\"errorCode\":403");
        User despues = usuarios.findById(ana.getId()).orElseThrow();
        assertThat(despues.getActive()).isTrue();
        assertThat(despues.getEmail()).isEqualTo("ana@ohchurus.com");
    }
}
