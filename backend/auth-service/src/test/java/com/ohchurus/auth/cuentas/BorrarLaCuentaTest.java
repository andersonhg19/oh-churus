package com.ohchurus.auth.cuentas;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.ohchurus.auth.client.DatosFinancieros;
import com.ohchurus.auth.entity.AuditLog;
import com.ohchurus.auth.entity.Role;
import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.repository.AuditLogRepository;
import com.ohchurus.auth.repository.RoleRepository;
import com.ohchurus.auth.repository.UserRepository;
import com.ohchurus.auth.security.ConfirmacionDeBorrado;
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

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Borrar la propia cuenta desde la app (Apple 5.1.1(v), Google Play, Ley 1581).
 * budget-service se simula: aqui se prueba lo que decide auth.
 */
@SpringBootTest
@DisplayName("Borrar la cuenta: doble confirmacion, primero los datos y luego la cuenta anonimizada")
class BorrarLaCuentaTest {

    @Autowired private WebApplicationContext contexto;
    @Autowired private UserRepository usuarios;
    @Autowired private RoleRepository roles;
    @Autowired private AuditLogRepository auditoria;
    @Autowired private PasswordEncoder cifrador;
    @Value("${secret}") private String secreto;
    @MockBean private DatosFinancieros datosFinancieros;

    private MockMvc mvc;
    private User ana;
    private String sesionDeAna;

    @BeforeEach
    void preparar() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
        usuarios.deleteAll();
        reset(datosFinancieros);
        when(datosFinancieros.borrarDatosDe(anyString(), anyString())).thenReturn(true);
        ana = usuarios.save(User.builder().name("Ana").email("ana@ohchurus.com")
                .password(cifrador.encode("ClaveDeAna1")).budgetStartDay(1).active(true)
                .emailVerifiedAt(LocalDateTime.now()).build());
        sesionDeAna = Sesiones.bearer(secreto, ana.getId(), ana.getEmail());
    }

    private String borrar(String clave, String palabra) throws Exception {
        return mvc.perform(post("/v1/users/delete-account").header("Authorization", sesionDeAna)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + clave + "\",\"confirmacion\":\"" + palabra + "\"}"))
                .andReturn().getResponse().getContentAsString();
    }

    private void sigueIntacta() {
        User u = usuarios.findById(ana.getId()).orElseThrow();
        assertThat(u.getActive()).isTrue();
        assertThat(u.getEmail()).isEqualTo("ana@ohchurus.com");
        assertThat(u.getErasedAt()).isNull();
    }

    @Test
    @DisplayName("sin escribir BORRAR no se borra nada, ni se le pide nada a budget")
    void sinLaPalabraNoSeBorra() throws Exception {
        assertThat(borrar("ClaveDeAna1", "si")).contains("\"correct\":false").contains("BORRAR");
        sigueIntacta();
        verify(datosFinancieros, never()).borrarDatosDe(any(), any());
    }

    @Test
    @DisplayName("con la contrasena equivocada no se borra nada")
    void conLaClaveEquivocadaNoSeBorra() throws Exception {
        assertThat(borrar("NoEsLaClave1", "BORRAR")).contains("\"correct\":false");
        sigueIntacta();
        verify(datosFinancieros, never()).borrarDatosDe(any(), any());
    }

    @Test
    @DisplayName("si budget no pudo borrar los datos, la cuenta queda como estaba")
    void siBudgetFallaNadaCambia() throws Exception {
        when(datosFinancieros.borrarDatosDe(anyString(), anyString())).thenReturn(false);
        assertThat(borrar("ClaveDeAna1", "BORRAR")).contains("\"correct\":false").contains("\"errorCode\":502");
        sigueIntacta();
    }

    @Test
    @DisplayName("bien confirmada: la cuenta queda anonimizada, no entra y su correo queda libre")
    void borradaYAnonimizada() throws Exception {
        auditoria.save(AuditLog.builder().actorUserId(ana.getId()).actorEmail("ana@ohchurus.com")
                .entityType("USER").entityId(ana.getId()).action(AuditLog.Accion.LOGIN)
                .occurredAt(LocalDateTime.now()).build());

        assertThat(borrar("ClaveDeAna1", "borrar ")).contains("\"correct\":true");

        User u = usuarios.findById(ana.getId()).orElseThrow();
        assertThat(u.getActive()).isFalse();
        assertThat(u.getName()).isEqualTo("Cuenta borrada");
        assertThat(u.getEmail()).isEqualTo("cuenta-borrada-" + ana.getId() + "@borrada.invalid");
        assertThat(u.getErasedAt()).isNotNull();
        assertThat(u.getEmailVerifiedAt()).isNull();
        assertThat(cifrador.matches("ClaveDeAna1", u.getPassword())).isFalse();

        assertThat(auditoria.findAll()).extracting(AuditLog::getActorEmail)
                .as("el registro de auditoria ya no guarda su correo")
                .doesNotContain("ana@ohchurus.com");

        String login = mvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"ana@ohchurus.com\",\"password\":\"ClaveDeAna1\"}"))
                .andReturn().getResponse().getContentAsString();
        assertThat(login).contains("\"correct\":false");

        String otraVez = mvc.perform(post("/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Ana\",\"email\":\"ana@ohchurus.com\",\"password\":\"ClaveDeAna2\","
                        + "\"aceptaPrivacidad\":true}"))
                .andReturn().getResponse().getContentAsString();
        assertThat(otraVez).as("el correo quedo libre para volver a registrarse").contains("\"correct\":true");
    }

    @Test
    @DisplayName("a budget le llega un comprobante firmado aparte, que no vale como sesion")
    void elComprobanteNoEsUnaSesion() throws Exception {
        borrar("ClaveDeAna1", "BORRAR");
        ArgumentCaptor<String> autorizacion = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> comprobante = ArgumentCaptor.forClass(String.class);
        verify(datosFinancieros).borrarDatosDe(autorizacion.capture(), comprobante.capture());

        assertThat(autorizacion.getValue()).isEqualTo(sesionDeAna);
        DecodedJWT c = JWT.require(Algorithm.HMAC256(secreto + "|" + ConfirmacionDeBorrado.PROPOSITO))
                .withIssuer(ConfirmacionDeBorrado.EMISOR).withAudience(ConfirmacionDeBorrado.PROPOSITO)
                .build().verify(comprobante.getValue());
        assertThat(c.getClaim("userId").asLong()).isEqualTo(ana.getId());
        assertThat(c.getExpiresAt().getTime() - System.currentTimeMillis()).isLessThanOrEqualTo(120_000);

        assertThatThrownBy(() -> JWT.require(Algorithm.HMAC256(secreto)).build().verify(comprobante.getValue()))
                .as("con el secreto de las sesiones no se puede verificar: no sirve como token de sesion")
                .isInstanceOf(JWTVerificationException.class);
    }

    @Test
    @DisplayName("la unica cuenta administradora no se puede borrar (la plataforma se quedaria sin admin)")
    void laUltimaAdminNoSeBorra() throws Exception {
        Role admin = roles.findByName("ADMIN").orElseThrow();
        Set<Role> deAna = new HashSet<>();
        deAna.add(admin);
        ana.setRoles(deAna);
        usuarios.save(ana);

        assertThat(borrar("ClaveDeAna1", "BORRAR")).contains("\"correct\":false");
        sigueIntacta();
        verify(datosFinancieros, never()).borrarDatosDe(any(), any());
    }
}
