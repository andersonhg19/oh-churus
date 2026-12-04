package com.ohchurus.budget.service.impl;

import com.ohchurus.budget.dto.input.BolsaDelMesDTO;
import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.entity.ProvisionMonth;
import com.ohchurus.budget.entity.ScheduledMovement;
import com.ohchurus.budget.enums.ScheduledKind;
import com.ohchurus.budget.repository.ProvisionMonthRepository;
import com.ohchurus.budget.repository.ScheduledMovementRepository;
import com.ohchurus.budget.util.CalendarioDeRecurrencias;
import com.ohchurus.budget.util.CalendarioDeRecurrencias.Ocurrencia;
import com.ohchurus.budget.util.ControlAcceso;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Ola 7.13: ajustar la plata por separar (programado PROVISION) en UN mes sin
 * tocar el programado. "Hubo fiesta: el mercado de este mes es 900.000",
 * "este mes no aplica" (0). Deshacer vuelve al valor de siempre.
 *
 * Reglas (guia 02, plata por separar):
 *  - Solo se guarda la excepcion; poner el valor de siempre es deshacer.
 *  - El presupuesto de la categoria en ESE periodo se mueve por la diferencia
 *    (PresupuestoQueSigueAlPlan). Como la copia al mes siguiente cuenta con el
 *    valor de cada mes (PresupuestoDeProgramados), el mes siguiente vuelve al
 *    de siempre.
 *  - No genera ningun pendiente: una bolsa no se paga, se gasta.
 */
@Slf4j
@Service
@Transactional
public class BolsaDelMesService {

    private final ScheduledMovementRepository programados;
    private final ProvisionMonthRepository bolsasDelMes;
    private final PresupuestoQueSigueAlPlan presupuesto;
    private final ControlAcceso acceso;

    public BolsaDelMesService(ScheduledMovementRepository programados, ProvisionMonthRepository bolsasDelMes,
                              PresupuestoQueSigueAlPlan presupuesto, ControlAcceso acceso) {
        this.programados = programados;
        this.bolsasDelMes = bolsasDelMes;
        this.presupuesto = presupuesto;
        this.acceso = acceso;
    }

    private record Bolsa(ScheduledMovement p, Ocurrencia o) {
        BigDecimal base() { return p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO; }
    }

    /** El programado y su ocurrencia, o el error que corresponde. */
    private Object buscar(BolsaDelMesDTO dto) {
        Optional<ScheduledMovement> encontrado = programados.findByIdAndActiveTrue(dto.getScheduledMovementId());
        if (encontrado.isEmpty() || !acceso.puedeVer(encontrado.get().getUserId(), encontrado.get().getCategoryId())) {
            return new ResultDTO(false, "Scheduled movement not found", 404);
        }
        ScheduledMovement p = encontrado.get();
        if (ScheduledKind.de(p.getKind()) != ScheduledKind.PROVISION) {
            return new ResultDTO(false, "Solo la plata por separar se ajusta por mes; un pago se cambia en su pendiente", 400);
        }
        Ocurrencia o = CalendarioDeRecurrencias.buscarPorClave(p, dto.getPeriodKey());
        if (o == null) {
            return new ResultDTO(false, "Ese mes no esta en el calendario de esta plata por separar", 400);
        }
        return new Bolsa(p, o);
    }

    public ResultDTO ajustar(Long yo, BolsaDelMesDTO dto) {
        BigDecimal monto = dto.getAmount();
        if (monto == null || monto.signum() < 0) {
            return new ResultDTO(false, "El valor del mes es 0 (no aplica) o mas", 400);
        }
        Object r = buscar(dto);
        if (r instanceof ResultDTO error) return error;
        Bolsa b = (Bolsa) r;
        PresupuestoQueSigueAlPlan.Foto antes = presupuesto.foto(yo, dto.getBudgetStartDay(), b.o().fecha());
        Optional<ProvisionMonth> ya = bolsasDelMes.findByScheduledMovementIdAndPeriodKey(b.p().getId(), b.o().clave());
        boolean deSiempre = monto.compareTo(b.base()) == 0;
        if (deSiempre) {
            /* El valor de siempre no es una excepcion. */
            ya.ifPresent(bolsasDelMes::delete);
        } else {
            ProvisionMonth fila = ya.orElseGet(() -> ProvisionMonth.builder()
                    .scheduledMovementId(b.p().getId()).periodKey(b.o().clave()).build());
            fila.setAmount(monto);
            fila.setCategoryId(b.p().getCategoryId());
            fila.setUserId(yo);
            bolsasDelMes.save(fila);
        }
        bolsasDelMes.flush();
        presupuesto.ajustar(antes, List.of(b.p().getCategoryId()));
        log.info("Provision {} month {} set to {} (base {}) by {}", b.p().getId(), b.o().clave(), monto, b.base(), yo);
        return new ResultDTO(respuesta(b, deSiempre ? b.base() : monto));
    }

    public ResultDTO deshacer(Long yo, BolsaDelMesDTO dto) {
        Object r = buscar(dto);
        if (r instanceof ResultDTO error) return error;
        Bolsa b = (Bolsa) r;
        Optional<ProvisionMonth> ya = bolsasDelMes.findByScheduledMovementIdAndPeriodKey(b.p().getId(), b.o().clave());
        if (ya.isPresent()) {
            PresupuestoQueSigueAlPlan.Foto antes = presupuesto.foto(yo, dto.getBudgetStartDay(), b.o().fecha());
            bolsasDelMes.delete(ya.get());
            bolsasDelMes.flush();
            presupuesto.ajustar(antes, List.of(b.p().getCategoryId()));
            log.info("Provision {} month {} back to base {} by {}", b.p().getId(), b.o().clave(), b.base(), yo);
        }
        return new ResultDTO(respuesta(b, b.base()));
    }

    private static Map<String, Object> respuesta(Bolsa b, BigDecimal monto) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scheduledMovementId", b.p().getId());
        m.put("periodKey", b.o().clave().toString());
        m.put("amount", monto);
        m.put("baseAmount", b.base());
        m.put("adjusted", monto.compareTo(b.base()) != 0);
        return m;
    }
}
