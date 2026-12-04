package com.ohchurus.budget.service.impl;

import com.ohchurus.budget.entity.Category;
import com.ohchurus.budget.entity.Movement;
import com.ohchurus.budget.entity.ScheduledMovement;
import com.ohchurus.budget.enums.CategoryType;
import com.ohchurus.budget.enums.ScheduledKind;
import com.ohchurus.budget.repository.CategoryRepository;
import com.ohchurus.budget.repository.MovementRepository;
import com.ohchurus.budget.repository.ProvisionMonthRepository;
import com.ohchurus.budget.repository.ScheduledMovementRepository;
import com.ohchurus.budget.util.CalendarioDeRecurrencias;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cuanto suman, por categoria de gasto, los programados de un periodo.
 *
 * Lo usa la copia del presupuesto para no arrastrar lo que ya termino: en
 * noviembre Deuda tenia 1.770.000 porque incluia el Exito (580.000); en
 * diciembre el Exito ya no esta, y copiar 1.770.000 era presupuestar una
 * cuota que no existe. La copia ajusta cada categoria por la diferencia de sus
 * programados entre los dos periodos, y conserva el margen que la persona le
 * puso encima a mano.
 *
 * Se cuenta con el monto del programado, no con lo pagado: si la luz de
 * noviembre llego mas cara, el presupuesto de diciembre no debe moverse por eso.
 * La excepcion es la bolsa con un valor propio en un mes (ola 7.13): ese mes
 * cuenta con su valor, y asi la copia al mes siguiente vuelve al de siempre.
 *
 * Un programado BORRADO no tiene fechas en el plan, pero si estuvo en el
 * periodo anterior (dejo pagos confirmados alli), su monto si estaba en el
 * presupuesto de ese periodo: se cuenta por sus pagos confirmados.
 */
@Component
public class PresupuestoDeProgramados {

    private final ScheduledMovementRepository programados;
    private final MovementRepository movimientos;
    private final CategoryRepository categorias;
    private final HouseholdServiceImpl hogares;
    private final ProvisionMonthRepository bolsasDelMes;

    public PresupuestoDeProgramados(ScheduledMovementRepository programados, MovementRepository movimientos,
                                    CategoryRepository categorias, HouseholdServiceImpl hogares,
                                    ProvisionMonthRepository bolsasDelMes) {
        this.programados = programados;
        this.movimientos = movimientos;
        this.categorias = categorias;
        this.hogares = hogares;
        this.bolsasDelMes = bolsasDelMes;
    }

    /** Categoria de gasto → lo que suman sus programados entre ini y fin (ambos incluidos). */
    public Map<Long, BigDecimal> porCategoria(Long yo, LocalDate ini, LocalDate fin) {
        List<Long> hIds = hogares.getHouseholdIds(yo);
        List<ScheduledMovement> lista = !hIds.isEmpty()
                ? programados.findHouseholdTodos(yo, hIds)
                : programados.findByUserId(yo);
        Map<Long, Category> cache = new HashMap<>();
        Map<Long, BigDecimal> out = new HashMap<>();
        for (ScheduledMovement p : lista) {
            Category c = cache.computeIfAbsent(p.getCategoryId(),
                    id -> categorias.findByIdAndActiveTrue(id).orElse(null));
            if (c == null || c.getType() == CategoryType.INCOME) continue;
            /* Lo que se paga con un ahorro no es presupuesto del mes (ola 7.9). */
            if (p.getFundedFromCategoryId() != null) continue;
            BigDecimal monto = p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO;
            if (Boolean.TRUE.equals(p.getActive()) && ScheduledKind.de(p.getKind()) == ScheduledKind.PROVISION) {
                BigDecimal suma = delPlanConAjustes(p, monto, ini, fin);
                if (suma != null) out.merge(c.getId(), suma, BigDecimal::add);
                continue;
            }
            long veces = Boolean.TRUE.equals(p.getActive()) ? fechasDelPlan(p, ini, fin) : pagosConfirmados(p, ini, fin);
            if (veces == 0) continue;
            out.merge(c.getId(), monto.multiply(BigDecimal.valueOf(veces)), BigDecimal::add);
        }
        return out;
    }

    /** La bolsa fecha por fecha, con el valor propio del mes si lo tiene. Null si no cae en el periodo. */
    private BigDecimal delPlanConAjustes(ScheduledMovement p, BigDecimal monto, LocalDate ini, LocalDate fin) {
        Map<LocalDate, BigDecimal> ajustes = new HashMap<>();
        bolsasDelMes.findByScheduledMovementId(p.getId()).forEach(a -> ajustes.put(a.getPeriodKey(), a.getAmount()));
        BigDecimal suma = null;
        for (CalendarioDeRecurrencias.Ocurrencia o : CalendarioDeRecurrencias.ocurrenciasHasta(p, fin.plusDays(3))) {
            if (o.fecha().isBefore(ini) || o.fecha().isAfter(fin)) continue;
            BigDecimal v = ajustes.getOrDefault(o.clave(), monto);
            suma = suma == null ? v : suma.add(v);
        }
        return suma;
    }

    private static long fechasDelPlan(ScheduledMovement p, LocalDate ini, LocalDate fin) {
        /* Unos dias de mas, y se filtra por la fecha real: con "dia habil
           anterior" el 28 que cae sabado se paga el 27 (igual que el plan). */
        return CalendarioDeRecurrencias.ocurrenciasHasta(p, fin.plusDays(3)).stream()
                .filter(o -> !o.fecha().isBefore(ini) && !o.fecha().isAfter(fin))
                .count();
    }

    private long pagosConfirmados(ScheduledMovement p, LocalDate ini, LocalDate fin) {
        return movimientos.findByScheduledMovementId(p.getId()).stream()
                .filter(m -> Boolean.TRUE.equals(m.getActive()) && Boolean.TRUE.equals(m.getConfirmed()))
                .map(Movement::getDate)
                .filter(d -> d != null && !d.isBefore(ini) && !d.isAfter(fin))
                .count();
    }
}
