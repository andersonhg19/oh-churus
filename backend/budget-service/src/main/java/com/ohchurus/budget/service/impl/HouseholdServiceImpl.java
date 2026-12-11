package com.ohchurus.budget.service.impl;

import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.entity.BudgetAllocation;
import com.ohchurus.budget.entity.Category;
import com.ohchurus.budget.entity.Household;
import com.ohchurus.budget.entity.HouseholdMember;
import com.ohchurus.budget.repository.BudgetAllocationRepository;
import com.ohchurus.budget.repository.CategoryRepository;
import com.ohchurus.budget.repository.HouseholdMemberRepository;
import com.ohchurus.budget.repository.HouseholdRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
public class HouseholdServiceImpl {

    private final HouseholdRepository householdRepository;
    private final HouseholdMemberRepository memberRepository;
    private final CategoryRepository categoryRepository;
    private final BudgetAllocationRepository allocationRepository;

    public HouseholdServiceImpl(HouseholdRepository householdRepository,
                                 HouseholdMemberRepository memberRepository,
                                 CategoryRepository categoryRepository,
                                 BudgetAllocationRepository allocationRepository) {
        this.householdRepository = householdRepository;
        this.memberRepository = memberRepository;
        this.categoryRepository = categoryRepository;
        this.allocationRepository = allocationRepository;
    }

    public ResultDTO create(String name, Long ownerUserId) {
        /* Una persona = un hogar. Aceptar una invitacion ya lo exigia; crear
           solo lo cuidaba la pantalla (escondiendo el boton), y un reintento de
           red o una llamada directa dejaba a la persona duena de dos hogares. */
        if (!memberRepository.findByUserIdAndActiveTrue(ownerUserId).isEmpty()) {
            return new ResultDTO(false, InvitacionesAlHogarService.YA_TIENES_HOGAR, 400);
        }
        try {
            Household household = Household.builder().name(name).active(true).build();
            household = householdRepository.save(household);

            HouseholdMember owner = HouseholdMember.builder()
                    .householdId(household.getId())
                    .userId(ownerUserId)
                    .role("OWNER")
                    .active(true)
                    .build();
            memberRepository.save(owner); olvidarApodos();

            log.info("Household created: id={}, name={}, owner={}", household.getId(), name, ownerUserId);
            return new ResultDTO(household);
        } catch (Exception e) {
            /* Sin esto, si falla el miembro OWNER el hogar ya guardado se
               confirma igual y queda un hogar sin dueno. */
            com.ohchurus.budget.util.Transacciones.revertir();
            log.error("Error creating household: {}", e.getMessage(), e);
            return new ResultDTO(false, "Error creating household", 500);
        }
    }

    /*
     * Invitar ya no vive aqui. invitarPorCorreo y addMember METIAN a la persona
     * en el hogar sin preguntarle; desde la ola de las tiendas entrar exige que
     * la persona acepte, y todo eso esta en InvitacionesAlHogarService.
     */

    public ResultDTO removeMember(Long householdId, Long userId) {
        try {
            if (!hogarExiste(householdId)) {
                return new ResultDTO(false, "Household not found", 404);
            }
            /* Saca el OWNER, o el propio miembro se sale. Antes solo el OWNER:
               a quien metian en un hogar no tenia forma de abandonarlo. */
            Long yo = com.ohchurus.budget.util.SecurityUtils.getAuthenticatedUserId();
            boolean meSalgo = yo != null && yo.equals(userId);
            if (!meSalgo && !esDuenoDelHogar(householdId)) {
                return new ResultDTO(false, "Household not found", 404);
            }
            var member = memberRepository.findByHouseholdIdAndUserIdAndActiveTrue(householdId, userId);
            if (member.isEmpty()) {
                return new ResultDTO(false, "Member not found", 404);
            }
            if ("OWNER".equals(member.get().getRole())) {
                return new ResultDTO(false, "Cannot remove the household owner", 400);
            }
            member.get().setActive(false);
            memberRepository.save(member.get()); olvidarApodos();
            limpiarRastroDelExpulsado(householdId, userId);
            return new ResultDTO(true, meSalgo ? "Saliste del nucleo familiar" : "Member removed", 0);
        } catch (Exception e) {
            com.ohchurus.budget.util.Transacciones.revertir();
            log.error("Error removing member: {}", e.getMessage(), e);
            return new ResultDTO(false, "Error removing member", 500);
        }
    }

    /**
     * Deja al expulsado con sus datos coherentes.
     *
     * Sacar a alguien solo apagaba su fila de miembro, y eso le rompia dos
     * cosas: sus subcategorias personales seguian colgando de una categoria del
     * hogar que ya no ve —desaparecian del arbol sin avisar— y sus asignaciones
     * de presupuesto sobre categorias del hogar quedaban activas apuntando a
     * algo invisible, descuadrando su presupuesto.
     */
    private void limpiarRastroDelExpulsado(Long householdId, Long expulsado) {
        List<Category> delHogar = categoryRepository.findByHouseholdIdAndActiveTrue(householdId);

        // Las subcategorias personales del expulsado suben a raiz: se ven de nuevo.
        for (Category padre : delHogar) {
            for (Category hijo : categoryRepository.findByParentIdAndActiveTrue(padre.getId())) {
                if (expulsado.equals(hijo.getUserId()) && hijo.getHouseholdId() == null) {
                    hijo.setParentId(null);
                    categoryRepository.save(hijo);
                    log.info("Subcategoria {} promovida a raiz tras la expulsion de {}",
                            hijo.getId(), expulsado);
                }
            }
        }

        // Sus asignaciones sobre lo del hogar se desactivan: ya no le competen.
        Map<Long, BudgetAllocation> huerfanas = new LinkedHashMap<>();
        List<Long> idsDelHogar = delHogar.stream().map(Category::getId).collect(Collectors.toList());
        if (!idsDelHogar.isEmpty()) {
            allocationRepository.findByUserIdAndActiveTrueAndCategoryIdIn(expulsado, idsDelHogar)
                    .forEach(a -> huerfanas.put(a.getId(), a));
        }
        allocationRepository.findByUserIdAndHouseholdIdAndActiveTrue(expulsado, householdId)
                .forEach(a -> huerfanas.put(a.getId(), a));

        for (BudgetAllocation asignacion : huerfanas.values()) {
            asignacion.setActive(false);
            allocationRepository.save(asignacion);
            log.info("Asignacion {} desactivada tras la expulsion de {}", asignacion.getId(), expulsado);
        }
    }

    /** ¿Existe el hogar y sigue activo? */
    private boolean hogarExiste(Long householdId) {
        return householdId != null && householdRepository.findByIdAndActiveTrue(householdId).isPresent();
    }

    /** ¿Quien pide esto es el OWNER de ese hogar? */
    private boolean esDuenoDelHogar(Long householdId) {
        Long yo = com.ohchurus.budget.util.SecurityUtils.getAuthenticatedUserId();
        if (yo == null || householdId == null) return false;
        return memberRepository.findByHouseholdIdAndUserIdAndActiveTrue(householdId, yo)
                .map(m -> "OWNER".equals(m.getRole()))
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public ResultDTO getByUser(Long userId) {
        try {
            List<HouseholdMember> memberships = memberRepository.findByUserIdAndActiveTrue(userId);
            List<Map<String, Object>> result = memberships.stream().map(m -> {
                Household h = householdRepository.findByIdAndActiveTrue(m.getHouseholdId()).orElse(null);
                List<HouseholdMember> members = memberRepository.findByHouseholdIdAndActiveTrue(m.getHouseholdId());
                Map<String, Object> map = new HashMap<>();
                map.put("householdId", m.getHouseholdId());
                map.put("name", h != null ? h.getName() : "");
                map.put("role", m.getRole());
                map.put("memberCount", members.size());
                map.put("members", members.stream().map(mem -> {
                    Map<String, Object> memMap = new HashMap<>();
                    memMap.put("userId", mem.getUserId());
                    memMap.put("role", mem.getRole());
                    memMap.put("displayName", mem.getDisplayName());
                    return memMap;
                }).collect(Collectors.toList()));
                return map;
            }).collect(Collectors.toList());
            return new ResultDTO(result);
        } catch (Exception e) {
            log.error("Error getting households: {}", e.getMessage(), e);
            return new ResultDTO(false, "Error getting households", 500);
        }
    }

    /**
     * Pone el apodo de un miembro. Puede hacerlo el OWNER del hogar o el
     * propio miembro; nadie de fuera, y nadie sobre un hogar ajeno.
     */
    @Transactional
    public ResultDTO ponerApodo(Long householdId, Long userId, String apodo) {
        try {
            Long yo = com.ohchurus.budget.util.SecurityUtils.getAuthenticatedUserId();
            Optional<HouseholdMember> quien = yo == null ? Optional.empty()
                    : memberRepository.findByHouseholdIdAndUserIdAndActiveTrue(householdId, yo);
            Optional<HouseholdMember> objetivo = memberRepository.findByHouseholdIdAndUserIdAndActiveTrue(householdId, userId);
            boolean puede = quien.isPresent() && objetivo.isPresent()
                    && ("OWNER".equals(quien.get().getRole()) || yo.equals(userId));
            if (!puede) return new ResultDTO(false, "Household not found", 404);
            HouseholdMember m = objetivo.get();
            m.setDisplayName(apodo != null && !apodo.isBlank() ? apodo.trim() : null);
            memberRepository.save(m); olvidarApodos();
            return new ResultDTO(true, "OK", 0);
        } catch (Exception e) {
            com.ohchurus.budget.util.Transacciones.revertir();
            log.error("Error setting display name: {}", e.getMessage(), e);
            return new ResultDTO(false, "Error setting display name", 500);
        }
    }

    /**
     * El apodo con el que el hogar llama a esta persona, o null. Si esta en
     * varios hogares se usa el primero que tenga apodo: en la practica es uno.
     */
    @Transactional(readOnly = true)
    public String apodoDe(Long userId) {
        if (userId == null) return null;
        /* Una peticion del estado pregunta el apodo una vez por cada fecha,
           pendiente y persona: se recuerda durante ESA peticion (fuera de una
           peticion web, como en un proceso programado, no se recuerda nada). */
        java.util.Map<Long, String> recordados = apodosDeEstaPeticion();
        if (recordados != null && recordados.containsKey(userId)) return recordados.get(userId);
        String apodo = memberRepository.findByUserIdAndActiveTrue(userId).stream()
                .map(HouseholdMember::getDisplayName)
                .filter(n -> n != null && !n.isBlank())
                .findFirst().orElse(null);
        if (recordados != null) recordados.put(userId, apodo);
        return apodo;
    }

    private static final String APODOS = HouseholdServiceImpl.class.getName() + ".apodos";

    /** Tras cambiar un miembro, lo recordado en esta peticion ya no vale. */
    private static void olvidarApodos() {
        org.springframework.web.context.request.RequestAttributes peticion =
                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (peticion != null) {
            peticion.removeAttribute(APODOS, org.springframework.web.context.request.RequestAttributes.SCOPE_REQUEST);
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.Map<Long, String> apodosDeEstaPeticion() {
        org.springframework.web.context.request.RequestAttributes peticion =
                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (peticion == null) return null;
        Object guardado = peticion.getAttribute(APODOS, org.springframework.web.context.request.RequestAttributes.SCOPE_REQUEST);
        if (guardado instanceof java.util.Map<?, ?> mapa) return (java.util.Map<Long, String>) mapa;
        java.util.Map<Long, String> nuevo = new java.util.HashMap<>();
        peticion.setAttribute(APODOS, nuevo, org.springframework.web.context.request.RequestAttributes.SCOPE_REQUEST);
        return nuevo;
    }

    /** Los ids de las personas con las que comparto algun hogar (yo incluido). */
    @Transactional(readOnly = true)
    public java.util.Set<Long> companerosDeHogar(Long userId) {
        java.util.Set<Long> ids = new java.util.LinkedHashSet<>();
        if (userId == null) return ids;
        ids.add(userId);
        for (Long h : getHouseholdIds(userId)) {
            memberRepository.findByHouseholdIdAndActiveTrue(h).forEach(m -> ids.add(m.getUserId()));
        }
        return ids;
    }

    @Transactional(readOnly = true)
    public List<Long> getHouseholdIds(Long userId) {
        return memberRepository.findByUserIdAndActiveTrue(userId).stream()
                .map(HouseholdMember::getHouseholdId)
                .collect(Collectors.toList());
    }
}
