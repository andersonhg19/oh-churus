package com.ohchurus.budget.service.impl;

import com.ohchurus.budget.client.DirectorioDeUsuarios;
import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.entity.Household;
import com.ohchurus.budget.entity.HouseholdInvitation;
import com.ohchurus.budget.entity.HouseholdMember;
import com.ohchurus.budget.repository.HouseholdInvitationRepository;
import com.ohchurus.budget.repository.HouseholdMemberRepository;
import com.ohchurus.budget.repository.HouseholdRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Las reglas de las invitaciones que dependen del reloj o que no se ven
 * facil por HTTP (el flujo completo esta en ElNucleoFamiliarSeUsaTest).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Invitaciones al hogar: vencen, no se adivinan y no meten a nadie sin aceptar")
class InvitacionesAlHogarTest {

    private static final Long HOGAR = 10L;
    private static final Long ANA = 1L;
    private static final Long BRUNO = 2L;
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    @Mock private HouseholdInvitationRepository invitaciones;
    @Mock private HouseholdRepository hogares;
    @Mock private HouseholdMemberRepository miembros;
    @Mock private DirectorioDeUsuarios directorio;

    private InvitacionesAlHogarService alMomento(String instante) {
        return new InvitacionesAlHogarService(invitaciones, hogares, miembros, directorio,
                Clock.fixed(Instant.parse(instante), BOGOTA));
    }

    private static void como(Long id) {
        var auth = new UsernamePasswordAuthenticationToken("u" + id, null, Collections.emptyList());
        auth.setDetails(id);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @BeforeEach
    void hogarVivo() {
        lenient().when(hogares.findByIdAndActiveTrue(HOGAR))
                .thenReturn(Optional.of(Household.builder().id(HOGAR).name("Casa").active(true).build()));
        lenient().when(miembros.findByHouseholdIdAndUserIdAndActiveTrue(HOGAR, ANA))
                .thenReturn(Optional.of(HouseholdMember.builder().householdId(HOGAR).userId(ANA).role("OWNER").active(true).build()));
        lenient().when(miembros.findByUserIdAndActiveTrue(BRUNO)).thenReturn(List.of());
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private HouseholdInvitation paraBruno(LocalDateTime vence) {
        return HouseholdInvitation.builder().id(5L).householdId(HOGAR).invitedBy(ANA).invitedUserId(BRUNO)
                .status(HouseholdInvitation.PENDIENTE).createdAt(vence.minusDays(7)).expiresAt(vence).build();
    }

    @Test
    @DisplayName("una invitacion vencida ya no sirve, ni un segundo despues")
    void vencida() {
        como(BRUNO);
        when(invitaciones.findById(5L)).thenReturn(Optional.of(paraBruno(LocalDateTime.of(2026, 12, 8, 10, 0))));

        ResultDTO r = alMomento("2026-12-08T15:00:00Z").aceptar(5L, null); // 10:00 en Bogota

        assertThat(r.isCorrect()).isFalse();
        verify(miembros, never()).save(any());
    }

    @Test
    @DisplayName("vigente, se acepta y la persona entra como MEMBER")
    void vigente() {
        como(BRUNO);
        when(invitaciones.findById(5L)).thenReturn(Optional.of(paraBruno(LocalDateTime.of(2026, 12, 8, 10, 0))));

        ResultDTO r = alMomento("2026-12-08T14:59:59Z").aceptar(5L, null);

        assertThat(r.isCorrect()).isTrue();
        verify(miembros).save(org.mockito.ArgumentMatchers.argThat(m ->
                BRUNO.equals(m.getUserId()) && "MEMBER".equals(m.getRole()) && HOGAR.equals(m.getHouseholdId())));
    }

    @Test
    @DisplayName("el codigo vale siete dias y se guarda solo su huella")
    void elCodigoSeGuardaConHuella() {
        como(ANA);
        when(invitaciones.save(any(HouseholdInvitation.class))).thenAnswer(i -> i.getArgument(0));

        ResultDTO r = alMomento("2026-12-01T15:00:00Z").crearCodigo(HOGAR);

        assertThat(r.isCorrect()).isTrue();
        @SuppressWarnings("unchecked")
        String codigo = (String) ((java.util.Map<String, Object>) r.getObject()).get("code");
        assertThat(codigo).matches("[A-Z2-9]{4}-[A-Z2-9]{4}");
        verify(invitaciones).save(org.mockito.ArgumentMatchers.argThat(i ->
                InvitacionesAlHogarService.huella(codigo.replace("-", "")).equals(i.getCodeHash())
                        && i.getExpiresAt().equals(LocalDateTime.of(2026, 12, 8, 10, 0))));
    }

    @Test
    @DisplayName("probar codigos al azar bloquea un rato, aunque luego se acierte")
    void adivinarBloquea() {
        como(BRUNO);
        InvitacionesAlHogarService servicio = alMomento("2026-12-01T15:00:00Z");
        when(invitaciones.findByCodeHash(any())).thenReturn(Optional.empty());
        for (int i = 0; i < InvitacionesAlHogarService.FALLOS_PERMITIDOS; i++) {
            assertThat(servicio.aceptar(null, "AAAA-AAA" + i).getErrorCode()).isEqualTo(400);
        }
        assertThat(servicio.aceptar(null, "BBBB-BBBB").getErrorCode()).isEqualTo(429);
        verify(miembros, never()).save(any());
    }

    @Test
    @DisplayName("el codigo se acepta como lo escriba la persona: minusculas, sin guion, con espacios")
    void normalizar() {
        assertThat(InvitacionesAlHogarService.normalizar(" abcd-2345 ")).isEqualTo("ABCD2345");
        assertThat(InvitacionesAlHogarService.nuevoCodigo()).hasSize(8).doesNotContain("0", "O", "1", "I", "L");
    }

    @Test
    @DisplayName("nadie se invita a si mismo ni invita dos veces a la misma persona")
    void sinDuplicados() {
        como(ANA);
        InvitacionesAlHogarService servicio = alMomento("2026-12-01T15:00:00Z");
        when(directorio.idPorCorreo("ana@ohchurus.com")).thenReturn(ANA);
        when(directorio.idPorCorreo("bruno@ohchurus.com")).thenReturn(BRUNO);
        when(invitaciones.findByInvitedUserIdAndStatus(BRUNO, HouseholdInvitation.PENDIENTE))
                .thenReturn(List.of(paraBruno(LocalDateTime.of(2026, 12, 5, 10, 0))));

        assertThat(servicio.invitarPorCorreo(HOGAR, "ana@ohchurus.com").isCorrect()).isTrue();
        assertThat(servicio.invitarPorCorreo(HOGAR, "bruno@ohchurus.com").isCorrect()).isTrue();

        verify(invitaciones, never()).save(any());
    }

    @Test
    @DisplayName("rechazar solo la puede quien fue invitada")
    void rechazarSoloLaInvitada() {
        como(3L);
        when(invitaciones.findById(5L)).thenReturn(Optional.of(paraBruno(LocalDateTime.of(2026, 12, 8, 10, 0))));

        assertThat(alMomento("2026-12-01T15:00:00Z").rechazar(5L).isCorrect()).isFalse();
        verify(invitaciones, never()).save(any());
    }
}
