package com.ohchurus.auth.cuentas;

import com.ohchurus.auth.client.CorreoSaliente;
import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Recuperar la contrasena y verificar el correo, de punta a punta, con un
 * SMTP de mentira que guarda lo que "envia".
 */
@SpringBootTest
@DisplayName("La cuenta se recupera por correo: el enlace llega solo a la duena y sirve una vez")
class LaCuentaSeRecuperaPorCorreoTest {

    @Autowired private WebApplicationContext contexto;
    @Autowired private UserRepository usuarios;
    @Autowired private PasswordEncoder cifrador;
    @Value("${secret}") private String secreto;
    @MockBean private CorreoSaliente correo;

    private MockMvc mvc;
    private User ana;

    @BeforeEach
    void preparar() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
        usuarios.deleteAll();
        reset(correo);
        when(correo.disponible()).thenReturn(true);
        ana = usuarios.save(User.builder().name("Ana").email("ana@ohchurus.com")
                .password(cifrador.encode("ClaveDeAna1")).budgetStartDay(1).active(true).build());
    }

    private String llamar(String ruta, String cuerpo, String token) throws Exception {
        var peticion = post(ruta).contentType(MediaType.APPLICATION_JSON).content(cuerpo);
        if (token != null) peticion = peticion.header("Authorization", token);
        return mvc.perform(peticion).andReturn().getResponse().getContentAsString();
    }

    /** El codigo que viaja en el correo (la linea despues de "copia este:"). */
    private String codigoDelCorreo(String para) {
        ArgumentCaptor<String> texto = ArgumentCaptor.forClass(String.class);
        verify(correo).enviar(eq(para), anyString(), texto.capture());
        Matcher m = Pattern.compile("copia este:\\n(\\S+)").matcher(texto.getValue());
        assertThat(m.find()).as("el correo trae el codigo").isTrue();
        return m.group(1);
    }

    @Test
    @DisplayName("la respuesta es la misma exista o no el correo, y solo se escribe a la duena")
    void noRevelaQuienTieneCuenta() throws Exception {
        String conCuenta = llamar("/v1/auth/password/forgot", "{\"email\":\"ana@ohchurus.com\"}", null);
        String sinCuenta = llamar("/v1/auth/password/forgot", "{\"email\":\"nadie@ohchurus.com\"}", null);
        assertThat(conCuenta).isEqualTo(sinCuenta).contains("\"correct\":true");
        verify(correo, times(1)).enviar(eq("ana@ohchurus.com"), anyString(), anyString());
        verify(correo, never()).enviar(eq("nadie@ohchurus.com"), anyString(), anyString());
    }

    @Test
    @DisplayName("con el codigo del correo se pone una clave nueva, y el codigo no sirve dos veces")
    void restablecerUnaVez() throws Exception {
        llamar("/v1/auth/password/forgot", "{\"email\":\"ana@ohchurus.com\"}", null);
        String codigo = codigoDelCorreo("ana@ohchurus.com");

        assertThat(llamar("/v1/auth/password/reset",
                "{\"token\":\"" + codigo + "\",\"password\":\"ClaveNueva2\"}", null)).contains("\"correct\":true");
        User despues = usuarios.findById(ana.getId()).orElseThrow();
        assertThat(cifrador.matches("ClaveNueva2", despues.getPassword())).isTrue();
        assertThat(despues.getEmailVerifiedAt()).as("le llego el correo: el correo es suyo").isNotNull();

        assertThat(llamar("/v1/auth/password/reset",
                "{\"token\":\"" + codigo + "\",\"password\":\"OtraClave3\"}", null))
                .contains("\"correct\":false").contains("\"errorCode\":400");
        assertThat(cifrador.matches("ClaveNueva2", usuarios.findById(ana.getId()).orElseThrow().getPassword())).isTrue();
    }

    @Test
    @DisplayName("la clave nueva cumple la misma politica que el registro")
    void laClaveNuevaEsSegura() throws Exception {
        llamar("/v1/auth/password/forgot", "{\"email\":\"ana@ohchurus.com\"}", null);
        String codigo = codigoDelCorreo("ana@ohchurus.com");
        assertThat(llamar("/v1/auth/password/reset", "{\"token\":\"" + codigo + "\",\"password\":\"123\"}", null))
                .contains("\"correct\":false");
        assertThat(cifrador.matches("ClaveDeAna1", usuarios.findById(ana.getId()).orElseThrow().getPassword())).isTrue();
    }

    @Test
    @DisplayName("pedirlo muchas veces seguidas no manda muchos correos")
    void noSeMandaUnCorreoTrasOtro() throws Exception {
        llamar("/v1/auth/password/forgot", "{\"email\":\"ana@ohchurus.com\"}", null);
        llamar("/v1/auth/password/forgot", "{\"email\":\"ana@ohchurus.com\"}", null);
        llamar("/v1/auth/password/forgot", "{\"email\":\"ana@ohchurus.com\"}", null);
        verify(correo, times(1)).enviar(eq("ana@ohchurus.com"), anyString(), anyString());
    }

    @Test
    @DisplayName("verificar el correo: se pide con sesion y se confirma con el codigo")
    void verificarElCorreo() throws Exception {
        String sesion = Sesiones.bearer(secreto, ana.getId(), ana.getEmail());
        assertThat(llamar("/v1/users/email/send-verification", "{}", sesion)).contains("\"correct\":true");
        String codigo = codigoDelCorreo("ana@ohchurus.com");

        assertThat(llamar("/v1/auth/email/verify", "{\"token\":\"" + codigo + "\"}", null)).contains("\"correct\":true");
        assertThat(usuarios.findById(ana.getId()).orElseThrow().getEmailVerifiedAt()).isNotNull();
        assertThat(llamar("/v1/users/get/" + ana.getId(), "{}", sesion)).contains("\"emailVerified\":true");
    }

    @Test
    @DisplayName("el codigo de verificar el correo no cambia la contrasena")
    void elCodigoDeVerificarNoCambiaLaClave() throws Exception {
        llamar("/v1/users/email/send-verification", "{}", Sesiones.bearer(secreto, ana.getId(), ana.getEmail()));
        String codigo = codigoDelCorreo("ana@ohchurus.com");
        assertThat(llamar("/v1/auth/password/reset",
                "{\"token\":\"" + codigo + "\",\"password\":\"ClaveNueva2\"}", null)).contains("\"correct\":false");
        assertThat(cifrador.matches("ClaveDeAna1", usuarios.findById(ana.getId()).orElseThrow().getPassword())).isTrue();
    }

    @Test
    @DisplayName("cambiar el correo deja el correo nuevo sin verificar")
    void elCorreoNuevoNoEstaVerificado() throws Exception {
        ana.setEmailVerifiedAt(java.time.LocalDateTime.now());
        usuarios.save(ana);
        llamar("/v1/users/save", "{\"id\":" + ana.getId() + ",\"name\":\"Ana\",\"email\":\"ana.nueva@ohchurus.com\"}",
                Sesiones.bearer(secreto, ana.getId(), ana.getEmail()));
        User despues = usuarios.findById(ana.getId()).orElseThrow();
        assertThat(despues.getEmail()).isEqualTo("ana.nueva@ohchurus.com");
        assertThat(despues.getEmailVerifiedAt()).isNull();
    }

    @Test
    @DisplayName("si el SMTP falla, la respuesta no cambia (no delata que el correo existe)")
    void unSmtpCaidoNoDelata() throws Exception {
        org.mockito.Mockito.doThrow(new RuntimeException("SMTP caido"))
                .when(correo).enviar(anyString(), anyString(), anyString());
        String conCuenta = llamar("/v1/auth/password/forgot", "{\"email\":\"ana@ohchurus.com\"}", null);
        String sinCuenta = llamar("/v1/auth/password/forgot", "{\"email\":\"nadie@ohchurus.com\"}", null);
        assertThat(conCuenta).isEqualTo(sinCuenta);
    }
}
