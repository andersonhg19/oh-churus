package com.ohchurus.auth.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ohchurus.auth.dto.input.AuthenticationRequest;
import com.ohchurus.auth.dto.input.AuthenticationResponse;
import com.ohchurus.auth.dto.input.UserRegisterDTO;
import com.ohchurus.auth.dto.input.UserSaveDTO;
import com.ohchurus.auth.dto.output.ResultDTO;
import com.ohchurus.auth.security.JWTAuthorizationFilter;
import com.ohchurus.auth.security.SecParams;
import com.ohchurus.auth.service.AuthenticationService;
import com.ohchurus.auth.service.UserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthenticationController.class)
@AutoConfigureMockMvc(addFilters = false)
class AuthenticationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private AuthenticationService authenticationService;

    @MockBean
    private UserService userService;

    @MockBean
    private JWTAuthorizationFilter jwtAuthorizationFilter;

    @MockBean
    private SecParams secParams;

    @MockBean
    private com.ohchurus.auth.config.CapacidadesDeLaInstalacion capacidades;

    @MockBean
    private com.ohchurus.auth.service.impl.RecuperacionDeCuentaService recuperacion;

    @MockBean
    private com.ohchurus.auth.security.FrenoDeEntradaPublica freno;

    @org.junit.jupiter.api.BeforeEach
    void registroAbierto() {
        when(capacidades.registroAbierto()).thenReturn(true);
        /* Sin frenar, salvo en las pruebas del freno. */
        org.mockito.Mockito.lenient().when(freno.proxiesDeConfianza()).thenReturn(1);
        org.mockito.Mockito.lenient().when(freno.registroPermitido(any(), any())).thenReturn(true);
        org.mockito.Mockito.lenient().when(freno.olvidoPermitido(any(), any())).thenReturn(true);
    }

    @Test
    @DisplayName("POST /v1/auth/login - Should return token on valid login")
    void loginSuccess() throws Exception {
        AuthenticationRequest request = new AuthenticationRequest();
        request.setEmail("test@ohchurus.com");
        request.setPassword("Password123!");

        AuthenticationResponse authResponse = new AuthenticationResponse();
        authResponse.setToken("jwt-token");
        authResponse.setEmail("test@ohchurus.com");
        authResponse.setName("Test");
        authResponse.setUserId(1L);

        when(authenticationService.authenticate(any())).thenReturn(authResponse);

        mockMvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.object.token").value("jwt-token"))
                .andExpect(jsonPath("$.object.email").value("test@ohchurus.com"));
    }

    @Test
    @DisplayName("POST /v1/auth/login - Should return error on invalid credentials")
    void loginFailure() throws Exception {
        AuthenticationRequest request = new AuthenticationRequest();
        request.setEmail("test@ohchurus.com");
        request.setPassword("wrong");

        when(authenticationService.authenticate(any())).thenThrow(new BadCredentialsException("Invalid"));

        mockMvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.errorCode").value(101))
                .andExpect(jsonPath("$.message").value("Correo o contraseña incorrectos"));
    }

    @Test
    @DisplayName("POST /v1/auth/login - demasiados intentos: errorCode 429 con mensaje en espanol")
    void loginBloqueado() throws Exception {
        when(authenticationService.authenticate(any()))
                .thenThrow(new com.ohchurus.auth.security.DemasiadosIntentosException());

        mockMvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"test@ohchurus.com\",\"password\":\"lo-que-sea\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.errorCode").value(429))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("Demasiados intentos")));
    }

    @Test
    @DisplayName("POST /v1/auth/register - contrasena debil (sin numero o corta) se rechaza")
    void registerClaveDebil() throws Exception {
        for (String debil : new String[]{"123456", "abcdefgh", "12345678", "abc1"}) {
            mockMvc.perform(post("/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"N\",\"email\":\"n@ohchurus.com\",\"password\":\"" + debil + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.correct").value(false))
                    .andExpect(jsonPath("$.message").value(
                            org.hamcrest.Matchers.containsString("'password'")));
        }
        verify(userService, never()).register(any());
    }

    @Test
    @DisplayName("POST /v1/auth/register - registra y devuelve sesion iniciada (token incluido)")
    void registerSuccess() throws Exception {
        UserRegisterDTO dto = new UserRegisterDTO();
        dto.setName("New User");
        dto.setEmail("new@ohchurus.com");
        dto.setPassword("Password123!");
        dto.setAceptaPrivacidad(true);

        when(userService.register(any())).thenReturn(new ResultDTO(true, "OK", 0));

        AuthenticationResponse sesion = new AuthenticationResponse();
        sesion.setToken("jwt-de-prueba");
        sesion.setEmail("new@ohchurus.com");
        sesion.setName("New User");
        sesion.setUserId(7L);
        when(authenticationService.authenticate(any())).thenReturn(sesion);

        mockMvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                /* El frontend lee authData.token nada mas registrarse. Antes el
                   backend devolvia el usuario SIN token y la persona quedaba
                   registrada pero sin sesion. */
                .andExpect(jsonPath("$.object.token").value("jwt-de-prueba"))
                .andExpect(jsonPath("$.object.userId").value(7));
    }

    @Test
    @DisplayName("POST /v1/auth/register - un 'id' en el cuerpo NO puede actualizar a nadie")
    void registerNoPuedeSecuestrarCuentas() throws Exception {
        /* El agujero que hubo: /register es publico y recibia un DTO con campo
           "id"; el servicio interpretaba "trae id" como "actualiza", asi que
           cualquiera SIN token podia cambiarle el correo y la contrasena a otro
           usuario y quedarse con su cuenta.

           Hoy el DTO de registro no tiene id: el campo se ignora y la ruta solo
           puede crear. Se comprueba por el comportamiento, que es lo que
           importa: jamas se llama al metodo que actualiza. */
        when(userService.register(any())).thenReturn(new ResultDTO(true, "OK", 0));
        AuthenticationResponse sesion = new AuthenticationResponse();
        sesion.setToken("t");
        when(authenticationService.authenticate(any())).thenReturn(sesion);

        mockMvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":1,\"name\":\"Intruso\",\"email\":\"intruso@evil.com\","
                                + "\"password\":\"Password123!\",\"aceptaPrivacidad\":true}"))
                .andExpect(status().isOk());

        verify(userService, never()).saveAndUpdate(any());
        verify(userService).register(any());
    }

    /* Estas dos pruebas exigian un 400 de Spring. Certificaban justo lo que
       rompe al frontend: toda la API habla ResultDTO con HTTP 200 y el
       frontend solo sabe leer eso, asi que un 400 en el registro se veia como
       "Request failed with status code 400" en vez de "falta el nombre".
       Ahora se exige 200, correct:false y el nombre del campo malo. */

    @Test
    @DisplayName("POST /v1/auth/register - sin nombre: 200 con correct:false y el campo que falla")
    void registerMissingName() throws Exception {
        UserSaveDTO dto = new UserSaveDTO();
        dto.setEmail("new@ohchurus.com");
        dto.setPassword("Password123!");
        // name is null -> @NotBlank should fail

        mockMvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("'name'")));
    }

    @Test
    @DisplayName("POST /v1/auth/register - correo mal escrito: 200 con correct:false y el campo que falla")
    void registerInvalidEmailFormat() throws Exception {
        UserSaveDTO dto = new UserSaveDTO();
        dto.setName("New User");
        dto.setEmail("not-an-email");
        dto.setPassword("Password123!");

        mockMvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("'email'")));
    }

    // --- El freno (plan-a-tope T4) ------------------------------------------

    @Test
    @DisplayName("registro frenado: 429 y no se crea nada")
    void registroFrenado() throws Exception {
        when(freno.registroPermitido(any(), any())).thenReturn(false);

        mockMvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ana\",\"email\":\"ana@ohchurus.com\",\"password\":\"Password123!\","
                                + "\"aceptaPrivacidad\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.errorCode").value(429));

        verify(userService, never()).register(any());
    }

    @Test
    @DisplayName("con el registro cerrado ni siquiera se gasta un intento del freno")
    void registroCerradoNoCuenta() throws Exception {
        when(capacidades.registroAbierto()).thenReturn(false);

        mockMvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ana\",\"email\":\"ana@ohchurus.com\",\"password\":\"Password123!\","
                                + "\"aceptaPrivacidad\":true}"))
                .andExpect(jsonPath("$.errorCode").value(403));

        verify(freno, never()).registroPermitido(any(), any());
    }

    @Test
    @DisplayName("IP frenada en el login: 429 sin mirar siquiera la contrasena")
    void loginFrenadoPorIp() throws Exception {
        when(freno.loginBloqueado(any())).thenReturn(true);

        mockMvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ana@ohchurus.com\",\"password\":\"Password123!\"}"))
                .andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.errorCode").value(429));

        verify(authenticationService, never()).authenticate(any());
    }

    @Test
    @DisplayName("un login fallido se anota contra la IP que vio el gateway")
    void loginFallidoCuentaPorIp() throws Exception {
        when(authenticationService.authenticate(any())).thenThrow(new BadCredentialsException("x"));

        mockMvc.perform(post("/v1/auth/login")
                        .header("X-Forwarded-For", "1.2.3.4, 100.64.0.10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ana@ohchurus.com\",\"password\":\"mala1234\"}"))
                .andExpect(jsonPath("$.errorCode").value(101));

        verify(freno).loginFallido("100.64.0.10");
    }

    @Test
    @DisplayName("olvide mi contrasena frenado: 429 y no sale ningun correo")
    void olvidoFrenado() throws Exception {
        when(freno.olvidoPermitido(any(), any())).thenReturn(false);

        mockMvc.perform(post("/v1/auth/password/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ana@ohchurus.com\"}"))
                .andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.errorCode").value(429));

        verify(recuperacion, never()).olvideMiClave(any());
    }
}
