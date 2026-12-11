package com.ohchurus.budget.service.impl;

import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.entity.Household;
import com.ohchurus.budget.entity.HouseholdMember;
import com.ohchurus.budget.repository.HouseholdMemberRepository;
import com.ohchurus.budget.repository.HouseholdRepository;
import com.ohchurus.budget.util.Transacciones;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Borra los datos financieros de una persona que borro su cuenta (Ley 1581,
 * supresion; Apple 5.1.1(v); Google Play).
 *
 * LA REGLA: SE BORRA LO PROPIO; LO DEL HOGAR SE QUEDA EN EL HOGAR. NUNCA SE
 * TOCAN LOS DATOS DE OTRA PERSONA.
 *
 * 1. Si comparte un hogar vivo con alguien mas (el "heredero": el OWNER, o si
 *    el OWNER era ella, el miembro mas antiguo, que pasa a OWNER):
 *    - las categorias del hogar que ella creo, sus programados, sus
 *      pendientes (lo que aun no se paga), su presupuesto y sus ajustes de
 *      bolsa EN CATEGORIAS DEL HOGAR pasan al heredero: son el plan comun y la
 *      otra persona los sigue necesitando;
 *    - los programados que le tocaba pagar a ella vuelven a quien los creo
 *      (payer_user_id nulo = quien lo creo);
 *    - los movimientos YA PAGADOS en categorias del hogar se conservan como
 *      historia del hogar (el mes que la otra persona ya vio no cambia), a
 *      nombre de un id cuya cuenta queda anonimizada en auth;
 *    - sale del hogar.
 *    Si vive sola en el hogar, el hogar se cierra (y se le quita el nombre) y
 *    todo cuenta como propio.
 * 2. Todo lo demas a su nombre se BORRA DE VERDAD: movimientos, programados,
 *    presupuesto, bolsas, tarjetas y sus pagos, categorias, invitaciones y
 *    sus filas en las tablas retiradas (cuentas, repartos, importacion). Una
 *    categoria suya que todavia usan filas ajenas (de alguien que salio antes
 *    de un hogar que ahora se cierra) no se puede borrar sin romper esas
 *    filas: se desactiva y se archiva sin su nombre. Asi pasa con un ahorro
 *    privado con el que se pagaron gastos comunes que se conservan: el gasto
 *    sigue siendo "pagado con un ahorro" (no gasto del sueldo del hogar). Lo
 *    que aun FALTABA pagar con un ahorro suyo pasa a pagarse con lo del mes.
 *
 * Todo en una transaccion: o se hace entero o no se hace nada (y auth no
 * anonimiza la cuenta).
 *
 * OJO CON RLS: las politicas de PostgreSQL estan dormidas porque la app
 * conecta como superusuario (03-backend-mapa.md, 6.1). Pasar filas al
 * heredero escribe filas con OTRO user_id, que un WITH CHECK
 * "user_id = oc_usuario_actual()" rechazaria. Antes de activar RLS con un
 * rol normal hay que darle a esto una funcion SECURITY DEFINER.
 */
@Slf4j
@Service
@Transactional
public class BorradoDeDatosService {

    @PersistenceContext
    private EntityManager em;

    private final HouseholdMemberRepository miembros;
    private final HouseholdRepository hogares;

    public BorradoDeDatosService(HouseholdMemberRepository miembros, HouseholdRepository hogares) {
        this.miembros = miembros;
        this.hogares = hogares;
    }

    public ResultDTO borrarDatosDe(Long yo) {
        if (yo == null) return new ResultDTO(false, "Usuario no encontrado", 404);
        try {
            Map<String, Object> resumen = new LinkedHashMap<>();
            List<Long> hogaresQueSiguen = new ArrayList<>();

            // ---------------------------------------------------- 1. hogares
            for (HouseholdMember yoAhi : miembros.findByUserIdAndActiveTrue(yo)) {
                Long h = yoAhi.getHouseholdId();
                Optional<Household> hogar = hogares.findByIdAndActiveTrue(h);
                List<HouseholdMember> otros = miembros.findByHouseholdIdAndActiveTrue(h).stream()
                        .filter(m -> !yo.equals(m.getUserId()))
                        .sorted(Comparator.comparing((HouseholdMember m) -> !"OWNER".equals(m.getRole()))
                                .thenComparing(HouseholdMember::getId))
                        .toList();
                if (hogar.isPresent() && !otros.isEmpty()) {
                    HouseholdMember heredero = otros.get(0);
                    if ("OWNER".equals(yoAhi.getRole())) {
                        heredero.setRole("OWNER");
                        miembros.save(heredero);
                    }
                    pasarLoComun(yo, h, heredero.getUserId());
                    hogaresQueSiguen.add(h);
                } else if (hogar.isPresent()) {
                    Household cerrado = hogar.get();
                    cerrado.setActive(false);
                    cerrado.setName("Hogar cerrado");
                    hogares.save(cerrado);
                }
            }
            em.flush();
            /* Los programados que le tocaba pagar vuelven a quien los creo. */
            ejecutar("UPDATE oc_budget_scheduled_movement SET payer_user_id = NULL WHERE payer_user_id = :yo", yo);
            /* Lo que FALTA pagar con un ahorro suyo (a esta altura solo le
               quedan las categorias privadas: lo comun ya paso al heredero) ya
               no puede salir de ahi: pasa a pagarse con lo del mes. Lo ya
               pagado con ese ahorro no se toca (ver categorias, abajo). */
            String susCategorias = "(SELECT c.id FROM oc_budget_category c WHERE c.user_id = :yo)";
            ejecutar("UPDATE oc_budget_movement SET funded_from_category_id = NULL WHERE user_id <> :yo "
                    + "AND confirmed = FALSE AND funded_from_category_id IN " + susCategorias, yo);
            ejecutar("UPDATE oc_budget_scheduled_movement SET funded_from_category_id = NULL WHERE user_id <> :yo "
                    + "AND funded_from_category_id IN " + susCategorias, yo);

            // ------------------------------------------- 2. borrar lo propio
            /* Lo que se conserva: lo ya pagado en categorias de hogares que
               siguen vivos (historia del hogar). */
            String conservado = hogaresQueSiguen.isEmpty() ? "FALSE"
                    : "(m.confirmed = TRUE AND m.category_id IN (SELECT c.id FROM oc_budget_category c "
                    + "WHERE c.household_id IN (" + idsSql(hogaresQueSiguen) + ")))";
            String movimientosABorrar = "SELECT m.id FROM oc_budget_movement m WHERE m.user_id = :yo AND NOT " + conservado;

            ejecutar("DELETE FROM oc_budget_movement_split WHERE user_id = :yo OR movement_id IN ("
                    + movimientosABorrar + ")", yo);
            ejecutar("DELETE FROM oc_budget_provision_month WHERE user_id = :yo OR scheduled_movement_id IN "
                    + "(SELECT s.id FROM oc_budget_scheduled_movement s WHERE s.user_id = :yo)", yo);
            ejecutar("DELETE FROM oc_budget_card_payment WHERE user_id = :yo OR card_id IN "
                    + "(SELECT k.id FROM oc_budget_card k WHERE k.user_id = :yo)", yo);
            /* Primero los hijos (sub-gastos) y luego los padres: no depende de
               que la base tenga el ON DELETE SET NULL de V2. */
            ejecutar("UPDATE oc_budget_movement SET parent_movement_id = NULL WHERE parent_movement_id IN ("
                    + movimientosABorrar + ")", yo);
            int movimientos = ejecutar("DELETE FROM oc_budget_movement WHERE id IN (SELECT x.id FROM ("
                    + movimientosABorrar + ") x)", yo);
            int programados = ejecutar("DELETE FROM oc_budget_scheduled_movement WHERE user_id = :yo", yo);
            int asignaciones = ejecutar("DELETE FROM oc_budget_allocation WHERE user_id = :yo", yo);
            int tarjetas = ejecutar("DELETE FROM oc_budget_card WHERE user_id = :yo", yo);
            ejecutar("DELETE FROM oc_budget_household_invitation WHERE invited_by = :yo OR invited_user_id = :yo", yo);

            /* Categorias: se sueltan sus hijas y se borran las que nadie usa. */
            ejecutar("UPDATE oc_budget_category SET parent_id = NULL WHERE parent_id IN "
                    + "(SELECT x.id FROM (SELECT c.id FROM oc_budget_category c WHERE c.user_id = :yo) x)", yo);
            int categorias = ejecutar("DELETE FROM oc_budget_category WHERE user_id = :yo "
                    + "AND NOT EXISTS (SELECT 1 FROM oc_budget_movement m WHERE m.category_id = oc_budget_category.id) "
                    + "AND NOT EXISTS (SELECT 1 FROM oc_budget_movement m WHERE m.funded_from_category_id = oc_budget_category.id) "
                    + "AND NOT EXISTS (SELECT 1 FROM oc_budget_scheduled_movement s WHERE s.category_id = oc_budget_category.id) "
                    + "AND NOT EXISTS (SELECT 1 FROM oc_budget_allocation a WHERE a.category_id = oc_budget_category.id)", yo);
            /* Las que quedan (otros aun las usan; p. ej. un ahorro privado con
               el que se pagaron gastos comunes que se conservan) se archivan
               SIN sus datos: ni su nombre ni su descripcion. Asi el gasto
               comun sigue contando como pagado con un ahorro y no como gasto
               del sueldo del hogar. */
            int categoriasDesactivadas = ejecutar(
                    "UPDATE oc_budget_category SET active = FALSE, name = 'Categoría archivada', description = NULL "
                    + "WHERE user_id = :yo", yo);

            /* Tablas de funciones retiradas en la ola 7: tambien son sus datos. */
            ejecutar("DELETE FROM oc_budget_account WHERE user_id = :yo", yo);
            ejecutar("DELETE FROM oc_budget_import_rule WHERE user_id = :yo", yo);
            ejecutar("DELETE FROM oc_budget_import_profile WHERE user_id = :yo", yo);

            ejecutar("DELETE FROM oc_budget_household_member WHERE user_id = :yo", yo);

            long conservados = hogaresQueSiguen.isEmpty() ? 0 : ((Number) em.createNativeQuery(
                    "SELECT COUNT(*) FROM oc_budget_movement m WHERE m.user_id = :yo")
                    .setParameter("yo", yo).getSingleResult()).longValue();

            resumen.put("movimientosBorrados", movimientos);
            resumen.put("programadosBorrados", programados);
            resumen.put("asignacionesBorradas", asignaciones);
            resumen.put("tarjetasBorradas", tarjetas);
            resumen.put("categoriasBorradas", categorias);
            resumen.put("categoriasDesactivadas", categoriasDesactivadas);
            resumen.put("movimientosQueSeQuedanEnElHogar", conservados);
            log.info("Datos de la persona {} borrados: {}", yo, resumen);
            return new ResultDTO(resumen);
        } catch (Exception e) {
            Transacciones.revertir();
            log.error("No se pudieron borrar los datos de {}: {}", yo, e.getMessage(), e);
            return new ResultDTO(false, "No se pudieron borrar los datos", 500);
        }
    }

    /** Lo comun que estaba a su nombre en el hogar h pasa al heredero. */
    private void pasarLoComun(Long yo, Long h, Long heredero) {
        em.createNativeQuery("UPDATE oc_budget_category SET user_id = :her WHERE user_id = :yo AND household_id = :h")
                .setParameter("her", heredero).setParameter("yo", yo).setParameter("h", h).executeUpdate();
        String delHogar = "(SELECT c.id FROM oc_budget_category c WHERE c.household_id = :h)";
        for (String sql : List.of(
                "UPDATE oc_budget_scheduled_movement SET user_id = :her WHERE user_id = :yo AND category_id IN " + delHogar,
                "UPDATE oc_budget_movement SET user_id = :her WHERE user_id = :yo AND confirmed = FALSE AND category_id IN " + delHogar,
                "UPDATE oc_budget_allocation SET user_id = :her WHERE user_id = :yo AND (household_id = :h OR category_id IN " + delHogar + ")",
                "UPDATE oc_budget_provision_month SET user_id = :her WHERE user_id = :yo AND category_id IN " + delHogar)) {
            em.createNativeQuery(sql)
                    .setParameter("her", heredero).setParameter("yo", yo).setParameter("h", h).executeUpdate();
        }
    }

    private int ejecutar(String sql, Long yo) {
        return em.createNativeQuery(sql).setParameter("yo", yo).executeUpdate();
    }

    /** Ids (Long del propio servidor, nunca texto del cliente) para un IN literal. */
    private static String idsSql(List<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id.longValue());
        }
        return sb.toString();
    }
}
