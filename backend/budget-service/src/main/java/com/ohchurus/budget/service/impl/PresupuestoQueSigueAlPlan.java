package com.ohchurus.budget.service.impl;

import com.ohchurus.budget.entity.BudgetAllocation;
import com.ohchurus.budget.repository.BudgetAllocationRepository;
import com.ohchurus.budget.util.PeriodUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;

/**
 * El presupuesto del periodo sigue a los programados que cambian A MITAD de
 * mes (ola 7.10).
 *
 * El presupuesto se copia al empezar el periodo, ajustado a los programados
 * (PresupuestoDeProgramados). Pero si despues se crea la caminadora, se borra
 * el gym o el celular sube, la asignacion ya copiada no se enteraba: quedaba
 * corta (o larga) y el mes siguiente se copiaba descuadrado, porque la copia
 * ajusta por la diferencia entre periodos y la diferencia ya no estaba.
 *
 * Antes de guardar o borrar un programado se toma una foto de lo que suman los
 * programados por categoria en el periodo actual; despues, cada categoria
 * tocada mueve su asignacion por la diferencia. Sin asignacion no se crea
 * ninguna: el estado ya usa lo planeado. Nunca baja de cero.
 */
@Component
public class PresupuestoQueSigueAlPlan {

    /** Lo que sumaban los programados del periodo antes del cambio. */
    public record Foto(Long yo, LocalDate inicio, LocalDate fin, Map<Long, BigDecimal> plan) {}

    private final PresupuestoDeProgramados programados;
    private final BudgetAllocationRepository asignaciones;

    public PresupuestoQueSigueAlPlan(PresupuestoDeProgramados programados, BudgetAllocationRepository asignaciones) {
        this.programados = programados;
        this.asignaciones = asignaciones;
    }

    /** Null si no se sabe el dia de corte: sin periodo no se toca nada. */
    public Foto foto(Long yo, Integer corte) {
        return foto(yo, corte, LocalDate.now());
    }

    /** La foto del periodo que contiene la fecha dada (ola 7.13: el mes que se ajusta puede no ser el de hoy). */
    public Foto foto(Long yo, Integer corte, LocalDate referencia) {
        if (yo == null || corte == null || referencia == null) return null;
        LocalDate inicio = PeriodUtils.getStartOfPeriod(corte, referencia);
        LocalDate fin = PeriodUtils.getEndOfPeriod(corte, inicio);
        return new Foto(yo, inicio, fin, programados.porCategoria(yo, inicio, fin));
    }

    public void ajustar(Foto antes, Collection<Long> categorias) {
        if (antes == null) return;
        Map<Long, BigDecimal> despues = programados.porCategoria(antes.yo(), antes.inicio(), antes.fin());
        categorias.stream().filter(Objects::nonNull).distinct().forEach(cat -> {
            BigDecimal delta = despues.getOrDefault(cat, BigDecimal.ZERO)
                    .subtract(antes.plan().getOrDefault(cat, BigDecimal.ZERO));
            if (delta.signum() == 0) return;
            asignaciones.findByCategoryIdAndPeriodStartAndActiveTrue(cat, antes.inicio()).ifPresent(a -> {
                BigDecimal nuevo = a.getAllocatedAmount().add(delta);
                a.setAllocatedAmount(nuevo.signum() < 0 ? BigDecimal.ZERO : nuevo);
                asignaciones.save(a);
            });
        });
    }
}
