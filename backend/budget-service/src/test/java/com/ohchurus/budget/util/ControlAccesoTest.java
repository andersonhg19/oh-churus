package com.ohchurus.budget.util;

import com.ohchurus.budget.entity.Category;
import com.ohchurus.budget.repository.CategoryRepository;
import com.ohchurus.budget.service.impl.HouseholdServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Ante la duda, NO: sin sesion, sin dueno, sin hogar o con un hogar ajeno, el
 * control de acceso responde que no. Lo que si se puede ver lo demuestra la
 * matriz de aislamiento con la app entera; aqui van los bordes.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Control de acceso: ante la duda, no")
class ControlAccesoTest {

    private static final Long YO = 1L;

    @Mock CategoryRepository categorias;
    @Mock HouseholdServiceImpl hogares;
    @InjectMocks ControlAcceso acceso;

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private static void conSesion() {
        var auth = new UsernamePasswordAuthenticationToken("yo@ohchurus.com", null, Collections.emptyList());
        auth.setDetails(YO);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    @DisplayName("sin sesion nada es mio ni de mi hogar")
    void sinSesion() {
        assertThat(acceso.esMio(YO)).isFalse();
        assertThat(acceso.esDeMiHogar(9L)).isFalse();
        verifyNoInteractions(hogares);
    }

    @Test
    @DisplayName("un dato sin dueno o sin hogar no es de nadie")
    void sinDuenoNiHogar() {
        conSesion();
        assertThat(acceso.esMio(null)).isFalse();
        assertThat(acceso.esDeMiHogar(null)).isFalse();
        assertThat(acceso.puedeVerCategoria(null)).isFalse();
        assertThat(acceso.puedeVer(7L, null)).isFalse();
    }

    @Test
    @DisplayName("si no se sabe en que hogares estoy, no es de mi hogar")
    void hogaresDesconocidos() {
        conSesion();
        when(hogares.getHouseholdIds(YO)).thenReturn(null);

        assertThat(acceso.esDeMiHogar(9L)).isFalse();
    }

    @Test
    @DisplayName("lo de una categoria borrada o de un hogar ajeno no se ve; lo de mi hogar si")
    void porCategoria() {
        conSesion();
        when(hogares.getHouseholdIds(YO)).thenReturn(List.of(9L));
        when(categorias.findByIdAndActiveTrue(30L)).thenReturn(Optional.empty());
        when(categorias.findByIdAndActiveTrue(31L)).thenReturn(Optional.of(Category.builder().id(31L).householdId(8L).build()));
        when(categorias.findByIdAndActiveTrue(32L)).thenReturn(Optional.of(Category.builder().id(32L).householdId(9L).build()));

        assertThat(acceso.puedeVer(7L, 30L)).isFalse();
        assertThat(acceso.puedeVer(7L, 31L)).isFalse();
        assertThat(acceso.puedeVer(7L, 32L)).isTrue();
        assertThat(acceso.puedeVer(YO, 30L)).as("lo mio se ve aunque la categoria ya no exista").isTrue();
        assertThat(acceso.puedeVerCategoria(Category.builder().userId(YO).build())).isTrue();
    }
}
