package com.ohchurus.budget.service;

import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.entity.BudgetAllocation;
import com.ohchurus.budget.entity.Category;
import com.ohchurus.budget.enums.CategoryType;
import com.ohchurus.budget.repository.BudgetAllocationRepository;
import com.ohchurus.budget.repository.CategoryRepository;
import com.ohchurus.budget.repository.MovementRepository;
import com.ohchurus.budget.service.impl.BudgetAllocationServiceImpl;
import com.ohchurus.budget.service.impl.HouseholdServiceImpl;
import com.ohchurus.budget.service.impl.PresupuestoDeProgramados;
import com.ohchurus.budget.util.ControlAcceso;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * El presupuesto que se ve y el que se copia al mes siguiente. Lo que se ve
 * depende de como esta la categoria HOY; lo que se copia, de lo que cambiaron
 * los programados entre un mes y otro.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Presupuesto: lo que se ve y lo que se copia")
class PresupuestoCopiaYVisiblesTest {

    private static final Long YO = 1L;
    private static final Long PAREJA = 2L;
    private static final LocalDate REF = LocalDate.of(2026, 12, 10);   // corte 28: periodo 28-nov a 27-dic

    @Mock BudgetAllocationRepository asignaciones;
    @Mock ControlAcceso acceso;
    @Mock MovementRepository movimientos;
    @Mock CategoryRepository categorias;
    @Mock HouseholdServiceImpl hogares;
    @Mock PresupuestoDeProgramados plan;

    @InjectMocks BudgetAllocationServiceImpl servicio;

    private static Category cat(Long id, Long dueno, Long hogar, CategoryType tipo) {
        return Category.builder().id(id).userId(dueno).householdId(hogar).name("C" + id)
                .type(tipo).active(true).build();
    }

    private static BudgetAllocation asig(Long id, Long categoria, String monto) {
        return BudgetAllocation.builder().id(id).userId(YO).categoryId(categoria)
                .periodStart(LocalDate.of(2026, 10, 28)).periodEnd(LocalDate.of(2026, 11, 27))
                .allocatedAmount(monto == null ? null : new BigDecimal(monto)).active(true).build();
    }

    @Nested
    @DisplayName("Lo que se ve")
    class LoQueSeVe {

        @Test
        @DisplayName("no se ve: la categoria borrada, la de ingreso, ni la privada de la pareja; si la del hogar")
        @SuppressWarnings("unchecked")
        void soloLoQueMeToca() {
            when(hogares.getHouseholdIds(YO)).thenReturn(List.of(9L));
            when(asignaciones.findAllForUserAndHousehold(eq(YO), anyList(), any())).thenReturn(List.of(
                    asig(1L, 10L, "100"), asig(2L, 11L, "100"), asig(3L, 12L, "100"), asig(4L, 13L, "100")));
            when(categorias.findByIdAndActiveTrue(10L)).thenReturn(Optional.empty());
            when(categorias.findByIdAndActiveTrue(11L)).thenReturn(Optional.of(cat(11L, YO, null, CategoryType.INCOME)));
            when(categorias.findByIdAndActiveTrue(12L)).thenReturn(Optional.of(cat(12L, PAREJA, null, CategoryType.EXPENSE)));
            when(categorias.findByIdAndActiveTrue(13L)).thenReturn(Optional.of(cat(13L, PAREJA, 9L, null)));

            ResultDTO r = servicio.list(YO, 28, REF);

            List<Map<String, Object>> lista = (List<Map<String, Object>>) r.getObject();
            assertThat(lista).singleElement().satisfies(m -> {
                assertThat(m.get("categoryId")).isEqualTo(13L);
                assertThat(m.get("shared")).isEqualTo(true);
                assertThat(m.get("categoryType")).isNull();
            });
        }
    }

    @Nested
    @DisplayName("Copiar del mes anterior")
    class Copiar {

        @Test
        @DisplayName("sin hogar: copia lo que falta, ajustado por los programados, y salta lo que ya esta o no aplica")
        void sinHogar() {
            when(hogares.getHouseholdIds(YO)).thenReturn(List.of());
            when(asignaciones.findByUserIdAndPeriodStartAndActiveTrue(eq(YO), any())).thenAnswer(i ->
                    LocalDate.of(2026, 10, 28).equals(i.getArgument(1))
                            ? List.of(asig(1L, 20L, "500"), asig(2L, 21L, "300"), asig(3L, 22L, "100"),
                                      asig(4L, 23L, null), asig(5L, 24L, "50"))
                            : List.of(asig(9L, 21L, "300")));
            when(categorias.findByIdAndActiveTrue(20L)).thenReturn(Optional.of(cat(20L, YO, null, CategoryType.EXPENSE)));
            when(categorias.findByIdAndActiveTrue(22L)).thenReturn(Optional.of(cat(22L, YO, null, CategoryType.EXPENSE)));
            when(categorias.findByIdAndActiveTrue(23L)).thenReturn(Optional.of(cat(23L, YO, null, CategoryType.EXPENSE)));
            when(categorias.findByIdAndActiveTrue(24L)).thenReturn(Optional.empty());
            /* Categoria 20: el programado subio 200 → 700. Categoria 22: su programado de 100
               termino → 0, no se copia. Categoria 23: sin monto y sin programado → 0. */
            when(plan.porCategoria(eq(YO), eq(LocalDate.of(2026, 10, 28)), any()))
                    .thenReturn(Map.of(20L, new BigDecimal("300"), 22L, new BigDecimal("100")));
            when(plan.porCategoria(eq(YO), eq(LocalDate.of(2026, 11, 28)), any()))
                    .thenReturn(Map.of(20L, new BigDecimal("500")));

            ResultDTO r = servicio.copiarDelAnterior(YO, 28, REF);

            ArgumentCaptor<BudgetAllocation> copiadas = ArgumentCaptor.forClass(BudgetAllocation.class);
            verify(asignaciones, times(1)).save(copiadas.capture());
            assertThat(copiadas.getValue().getCategoryId()).isEqualTo(20L);
            assertThat(copiadas.getValue().getAllocatedAmount()).isEqualByComparingTo("700");
            assertThat(copiadas.getValue().getPeriodStart()).isEqualTo(LocalDate.of(2026, 11, 28));
            assertThat(((Map<?, ?>) r.getObject()).get("copied")).isEqualTo(1);
        }

        @Test
        @DisplayName("automatico: lo que se borro a mano este mes cuenta como 'ya esta' y no resucita")
        void automaticoNoResucitaLoBorrado() {
            when(hogares.getHouseholdIds(YO)).thenReturn(List.of(9L));
            when(asignaciones.findAllForUserAndHousehold(eq(YO), anyList(), any())).thenAnswer(i ->
                    LocalDate.of(2026, 10, 28).equals(i.getArgument(2)) ? List.of(asig(1L, 20L, "500")) : List.of());
            BudgetAllocation borrada = asig(7L, 20L, "500");
            borrada.setActive(false);
            when(asignaciones.findAllForUserAndHouseholdIncluyendoBorradas(eq(YO), anyList(), any()))
                    .thenReturn(List.of(borrada));
            when(plan.porCategoria(eq(YO), any(), any())).thenReturn(Map.of());

            ResultDTO r = servicio.copiarDelAnterior(YO, 28, REF, true);

            verify(asignaciones, never()).save(any());
            assertThat(((Map<?, ?>) r.getObject()).get("copied")).isEqualTo(0);
        }

        @Test
        @DisplayName("automatico sin hogar mira tambien lo borrado de la persona")
        void automaticoSinHogar() {
            when(hogares.getHouseholdIds(YO)).thenReturn(List.of());
            when(asignaciones.findByUserIdAndPeriodStartAndActiveTrue(eq(YO), any())).thenReturn(List.of());
            when(asignaciones.findByUserIdAndPeriodStart(eq(YO), any())).thenReturn(List.of());
            when(plan.porCategoria(eq(YO), any(), any())).thenReturn(Map.of());

            assertThat(servicio.copiarDelAnterior(YO, null, null, true).isCorrect()).isTrue();
            verify(asignaciones).findByUserIdAndPeriodStart(eq(YO), any());
        }

        @Test
        @DisplayName("si la base falla responde 500")
        void baseFalla() {
            when(hogares.getHouseholdIds(YO)).thenThrow(new RuntimeException("base caida"));

            assertThat(servicio.copiarDelAnterior(YO, 28, REF).getErrorCode()).isEqualTo(500);
        }
    }
}
