package com.ohchurus.budget.service;

import com.ohchurus.budget.client.DirectorioDeUsuarios;
import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.entity.Household;
import com.ohchurus.budget.entity.HouseholdMember;
import com.ohchurus.budget.repository.BudgetAllocationRepository;
import com.ohchurus.budget.repository.CategoryRepository;
import com.ohchurus.budget.repository.HouseholdMemberRepository;
import com.ohchurus.budget.repository.HouseholdRepository;
import com.ohchurus.budget.service.impl.HouseholdServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Los bordes del nucleo familiar que las otras pruebas no recorren: quien
 * puede poner un apodo, el apodo recordado durante una peticion (y olvidado
 * en cuanto cambia un miembro), y las entradas nulas que no deben abrir nada.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Nucleo familiar: apodos y bordes")
class HouseholdApodosYBordesTest {

    private static final Long HOGAR = 10L;
    private static final Long ANDY = 3L;
    private static final Long SAMY = 4L;

    @Mock HouseholdRepository hogares;
    @Mock HouseholdMemberRepository miembros;
    @Mock CategoryRepository categorias;
    @Mock BudgetAllocationRepository asignaciones;
    @Mock DirectorioDeUsuarios directorio;

    @InjectMocks HouseholdServiceImpl servicio;

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    private static void comoUsuario(Long id) {
        var auth = new UsernamePasswordAuthenticationToken("x@ohchurus.com", null, Collections.emptyList());
        auth.setDetails(id);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private static HouseholdMember miembro(Long usuario, String rol, String apodo) {
        return HouseholdMember.builder().id(usuario * 100).householdId(HOGAR).userId(usuario)
                .role(rol).displayName(apodo).active(true).build();
    }

    private static void dentroDeUnaPeticionWeb() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    @Nested
    @DisplayName("Poner apodo")
    class PonerApodo {

        @Test
        @DisplayName("sin sesion no se puede")
        void sinSesion() {
            when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, SAMY))
                    .thenReturn(Optional.of(miembro(SAMY, "MEMBER", null)));

            assertThat(servicio.ponerApodo(HOGAR, SAMY, "Samy").getErrorCode()).isEqualTo(404);
            verify(miembros, never()).save(any());
        }

        @Test
        @DisplayName("un miembro no le pone apodo a otro miembro")
        void miembroAOtro() {
            comoUsuario(SAMY);
            when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, SAMY))
                    .thenReturn(Optional.of(miembro(SAMY, "MEMBER", null)));
            when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, ANDY))
                    .thenReturn(Optional.of(miembro(ANDY, "OWNER", null)));

            assertThat(servicio.ponerApodo(HOGAR, ANDY, "Otro").getErrorCode()).isEqualTo(404);
            verify(miembros, never()).save(any());
        }

        @Test
        @DisplayName("a quien no esta en el hogar no se le pone apodo")
        void objetivoFuera() {
            comoUsuario(ANDY);
            when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, ANDY))
                    .thenReturn(Optional.of(miembro(ANDY, "OWNER", null)));
            when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, 99L)).thenReturn(Optional.empty());

            assertThat(servicio.ponerApodo(HOGAR, 99L, "Nadie").getErrorCode()).isEqualTo(404);
        }

        @Test
        @DisplayName("el propio miembro se pone el suyo, sin espacios sobrantes")
        void elPropio() {
            comoUsuario(SAMY);
            HouseholdMember samy = miembro(SAMY, "MEMBER", null);
            when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, SAMY)).thenReturn(Optional.of(samy));

            assertThat(servicio.ponerApodo(HOGAR, SAMY, "  Samy  ").isCorrect()).isTrue();
            assertThat(samy.getDisplayName()).isEqualTo("Samy");
        }

        @Test
        @DisplayName("un apodo en blanco se guarda como sin apodo")
        void enBlanco() {
            comoUsuario(ANDY);
            HouseholdMember andy = miembro(ANDY, "OWNER", "Viejo");
            when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, ANDY)).thenReturn(Optional.of(andy));

            assertThat(servicio.ponerApodo(HOGAR, ANDY, "   ").isCorrect()).isTrue();
            assertThat(andy.getDisplayName()).isNull();
        }

        @Test
        @DisplayName("si la base falla responde 500 y no revienta")
        void baseFalla() {
            comoUsuario(ANDY);
            when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, ANDY))
                    .thenThrow(new RuntimeException("base caida"));

            assertThat(servicio.ponerApodo(HOGAR, ANDY, "Andy").getErrorCode()).isEqualTo(500);
        }
    }

    @Nested
    @DisplayName("Apodo recordado en la peticion")
    class ApodoRecordado {

        @Test
        @DisplayName("sin usuario no hay apodo")
        void sinUsuario() {
            assertThat(servicio.apodoDe(null)).isNull();
            verifyNoInteractions(miembros);
        }

        @Test
        @DisplayName("dentro de una peticion se pregunta una sola vez por persona, aunque no tenga apodo")
        void unaSolaVez() {
            dentroDeUnaPeticionWeb();
            when(miembros.findByUserIdAndActiveTrue(SAMY))
                    .thenReturn(List.of(miembro(SAMY, "MEMBER", " "), miembro(SAMY, "MEMBER", "Samy")));
            when(miembros.findByUserIdAndActiveTrue(ANDY)).thenReturn(List.of(miembro(ANDY, "OWNER", null)));

            assertThat(servicio.apodoDe(SAMY)).isEqualTo("Samy");
            assertThat(servicio.apodoDe(SAMY)).isEqualTo("Samy");
            assertThat(servicio.apodoDe(ANDY)).isNull();
            assertThat(servicio.apodoDe(ANDY)).isNull();

            verify(miembros, times(1)).findByUserIdAndActiveTrue(SAMY);
            verify(miembros, times(1)).findByUserIdAndActiveTrue(ANDY);
        }

        @Test
        @DisplayName("al cambiar un apodo, lo recordado se olvida y se ve el nuevo")
        void cambiarOlvida() {
            dentroDeUnaPeticionWeb();
            comoUsuario(SAMY);
            HouseholdMember samy = miembro(SAMY, "MEMBER", "Samy");
            when(miembros.findByUserIdAndActiveTrue(SAMY)).thenAnswer(i -> List.of(samy));
            when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, SAMY)).thenReturn(Optional.of(samy));

            assertThat(servicio.apodoDe(SAMY)).isEqualTo("Samy");
            servicio.ponerApodo(HOGAR, SAMY, "Sami");

            assertThat(servicio.apodoDe(SAMY)).isEqualTo("Sami");
        }

        @Test
        @DisplayName("fuera de una peticion web no se recuerda nada")
        void fueraDeUnaPeticion() {
            when(miembros.findByUserIdAndActiveTrue(SAMY)).thenReturn(List.of(miembro(SAMY, "MEMBER", "Samy")));

            servicio.apodoDe(SAMY);
            servicio.apodoDe(SAMY);

            verify(miembros, times(2)).findByUserIdAndActiveTrue(SAMY);
        }
    }

    @Nested
    @DisplayName("Entradas nulas")
    class EntradasNulas {

        @Test
        @DisplayName("companeros de nadie: lista vacia")
        void companerosDeNadie() {
            assertThat(servicio.companerosDeHogar(null)).isEmpty();
        }

        @Test
        @DisplayName("sacar de un hogar sin id: no existe")
        void sacarSinHogar() {
            comoUsuario(ANDY);
            assertThat(servicio.removeMember(null, SAMY).getErrorCode()).isEqualTo(404);
        }

        @Test
        @DisplayName("sin sesion nadie saca a nadie")
        void sacarSinSesion() {
            when(hogares.findByIdAndActiveTrue(HOGAR)).thenReturn(Optional.of(Household.builder().id(HOGAR).active(true).build()));

            assertThat(servicio.removeMember(HOGAR, SAMY).getErrorCode()).isEqualTo(404);
            verify(miembros, never()).save(any());
        }

        @Test
        @DisplayName("agregar sin persona: el mismo mensaje de siempre, no se guarda nada")
        void agregarSinPersona() {
            comoUsuario(ANDY);
            when(hogares.findByIdAndActiveTrue(HOGAR)).thenReturn(Optional.of(Household.builder().id(HOGAR).active(true).build()));
            when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, ANDY))
                    .thenReturn(Optional.of(miembro(ANDY, "OWNER", null)));

            ResultDTO r = servicio.addMember(HOGAR, null);

            assertThat(r.getErrorCode()).isEqualTo(400);
            verify(miembros, never()).save(any());
        }

        @Test
        @DisplayName("si el hogar de una membresia ya no existe, sale sin nombre en vez de fallar")
        void hogarSinNombre() {
            when(miembros.findByUserIdAndActiveTrue(ANDY)).thenReturn(List.of(miembro(ANDY, "OWNER", null)));
            when(hogares.findByIdAndActiveTrue(HOGAR)).thenReturn(Optional.empty());
            when(miembros.findByHouseholdIdAndActiveTrue(HOGAR)).thenReturn(List.of(miembro(ANDY, "OWNER", null)));

            ResultDTO r = servicio.getByUser(ANDY);

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> lista = (List<Map<String, Object>>) r.getObject();
            assertThat(lista).singleElement().satisfies(h -> assertThat(h.get("name")).isEqualTo(""));
        }

        @Test
        @DisplayName("si la base falla al crear el hogar, responde 500")
        void crearFalla() {
            when(hogares.save(any())).thenThrow(new RuntimeException("base caida"));

            assertThat(servicio.create("Casa", ANDY).getErrorCode()).isEqualTo(500);
            ArgumentCaptor<HouseholdMember> guardado = ArgumentCaptor.forClass(HouseholdMember.class);
            verify(miembros, never()).save(guardado.capture());
        }
    }
}
