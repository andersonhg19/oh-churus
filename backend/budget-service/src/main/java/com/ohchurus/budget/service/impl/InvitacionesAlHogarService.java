package com.ohchurus.budget.service.impl;

import com.ohchurus.budget.client.DirectorioDeUsuarios;
import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.entity.Household;
import com.ohchurus.budget.entity.HouseholdInvitation;
import com.ohchurus.budget.entity.HouseholdMember;
import com.ohchurus.budget.repository.HouseholdInvitationRepository;
import com.ohchurus.budget.repository.HouseholdMemberRepository;
import com.ohchurus.budget.repository.HouseholdRepository;
import com.ohchurus.budget.util.SecurityUtils;
import com.ohchurus.budget.util.Transacciones;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Entrar a un hogar exige que la persona invitada ACEPTE.
 *
 * Antes "invitar por correo" metia a la persona en el hogar sin preguntarle:
 * aparecia viendo las finanzas comunes de otra gente sin haberlo pedido. Ahora:
 *
 *  - POR CORREO: el dueno escribe el correo; si esa persona tiene cuenta y no
 *    esta en otro hogar, le queda una invitacion PENDIENTE que ve en
 *    Ajustes > Hogar y acepta o rechaza. La respuesta al dueno es la misma
 *    exista o no el correo (no se averigua quien tiene cuenta).
 *  - POR CODIGO: el dueno genera un codigo de 8 caracteres (vale 7 dias, uno
 *    vivo por hogar) y lo comparte por fuera. Quien lo escribe y acepta,
 *    entra. Sirve sin SMTP y sin saber el correo de nadie. Se guarda solo su
 *    SHA-256, y fallar el codigo muchas veces bloquea un rato.
 *
 * Reglas comunes: solo el OWNER invita; una persona = un hogar activo (para
 * aceptar hay que salir antes del propio); una invitacion vencida, aceptada,
 * rechazada o cancelada ya no sirve.
 */
@Slf4j
@Service
@Transactional
public class InvitacionesAlHogarService {

    static final Duration VIGENCIA = Duration.ofDays(7);
    static final int FALLOS_PERMITIDOS = 5;
    static final Duration VENTANA_DE_FALLOS = Duration.ofMinutes(15);
    /** Sin 0/O, 1/I/L: se dicta por telefono sin confundirse. */
    private static final String ALFABETO = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int LARGO = 8;
    private static final SecureRandom AZAR = new SecureRandom();

    static final String INVITACION_ENVIADA =
            "Invitación enviada. Si esa persona tiene cuenta y no está en otro hogar, la verá en "
                    + "Ajustes › Hogar y tendrá que aceptarla.";
    static final String CODIGO_INVALIDO = "El código no es válido o ya venció. Pide uno nuevo.";
    static final String YA_TIENES_HOGAR =
            "Ya perteneces a un hogar. Para unirte a otro, primero sal del tuyo en Ajustes › Hogar.";

    private final HouseholdInvitationRepository invitaciones;
    private final HouseholdRepository hogares;
    private final HouseholdMemberRepository miembros;
    private final DirectorioDeUsuarios directorio;
    private final Clock reloj;
    private final Map<Long, Deque<Instant>> fallosPorPersona = new ConcurrentHashMap<>();

    @Autowired
    public InvitacionesAlHogarService(HouseholdInvitationRepository invitaciones,
                                      HouseholdRepository hogares,
                                      HouseholdMemberRepository miembros,
                                      DirectorioDeUsuarios directorio) {
        this(invitaciones, hogares, miembros, directorio, Clock.systemDefaultZone());
    }

    InvitacionesAlHogarService(HouseholdInvitationRepository invitaciones,
                               HouseholdRepository hogares,
                               HouseholdMemberRepository miembros,
                               DirectorioDeUsuarios directorio,
                               Clock reloj) {
        this.invitaciones = invitaciones;
        this.hogares = hogares;
        this.miembros = miembros;
        this.directorio = directorio;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ dueno

    /** Invitar por correo: deja una invitacion pendiente; no mete a nadie. */
    public ResultDTO invitarPorCorreo(Long householdId, String correo) {
        try {
            Long yo = SecurityUtils.getAuthenticatedUserId();
            if (!esDueno(householdId, yo)) {
                return new ResultDTO(false, "Household not found", 404);
            }
            Long invitado = directorio.idPorCorreo(correo);
            /* Mismo mensaje en todos los casos: que el correo no exista, que
               ya tenga hogar o que sea uno mismo no se distingue desde fuera. */
            if (invitado != null && !invitado.equals(yo) && !tieneHogarActivo(invitado)
                    && !yaTienePendiente(householdId, invitado)) {
                LocalDateTime ahora = ahora();
                invitaciones.save(HouseholdInvitation.builder()
                        .householdId(householdId).invitedBy(yo).invitedUserId(invitado)
                        .status(HouseholdInvitation.PENDIENTE)
                        .createdAt(ahora).expiresAt(ahora.plus(VIGENCIA))
                        .build());
                log.info("Invitacion por correo al hogar {} (pendiente de aceptar)", householdId);
            }
            return new ResultDTO(true, INVITACION_ENVIADA, 0);
        } catch (Exception e) {
            Transacciones.revertir();
            log.error("Error invitando por correo: {}", e.getMessage(), e);
            return new ResultDTO(false, "Error adding member", 500);
        }
    }

    /**
     * Un codigo nuevo para compartir. Cancela el anterior que siguiera vivo:
     * un hogar tiene un solo codigo valido a la vez.
     */
    public ResultDTO crearCodigo(Long householdId) {
        try {
            Long yo = SecurityUtils.getAuthenticatedUserId();
            if (!esDueno(householdId, yo)) {
                return new ResultDTO(false, "Household not found", 404);
            }
            LocalDateTime ahora = ahora();
            for (HouseholdInvitation vieja : invitaciones.findByHouseholdIdAndStatus(householdId,
                    HouseholdInvitation.PENDIENTE)) {
                if (vieja.getCodeHash() != null) {
                    vieja.setStatus(HouseholdInvitation.CANCELADA);
                    vieja.setRespondedBy(yo);
                    vieja.setRespondedAt(ahora);
                    invitaciones.save(vieja);
                }
            }
            String codigo = nuevoCodigo();
            HouseholdInvitation inv = invitaciones.save(HouseholdInvitation.builder()
                    .householdId(householdId).invitedBy(yo)
                    .codeHash(huella(codigo))
                    .status(HouseholdInvitation.PENDIENTE)
                    .createdAt(ahora).expiresAt(ahora.plus(VIGENCIA))
                    .build());
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("code", codigo.substring(0, 4) + "-" + codigo.substring(4));
            r.put("expiresAt", inv.getExpiresAt().toString());
            return new ResultDTO(r);
        } catch (Exception e) {
            Transacciones.revertir();
            log.error("Error creando el codigo de invitacion: {}", e.getMessage(), e);
            return new ResultDTO(false, "Error creating invitation", 500);
        }
    }

    // --------------------------------------------------------------- invitada

    /** Las invitaciones por correo que me esperan (vigentes y a hogares vivos). */
    @Transactional(readOnly = true)
    public ResultDTO misInvitaciones() {
        Long yo = SecurityUtils.getAuthenticatedUserId();
        if (yo == null) return new ResultDTO(List.of());
        LocalDateTime ahora = ahora();
        List<Map<String, Object>> lista = invitaciones.findByInvitedUserIdAndStatus(yo, HouseholdInvitation.PENDIENTE)
                .stream()
                .filter(i -> ahora.isBefore(i.getExpiresAt()))
                .map(i -> {
                    Optional<Household> h = hogares.findByIdAndActiveTrue(i.getHouseholdId());
                    if (h.isEmpty()) return null;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("invitationId", i.getId());
                    m.put("householdId", i.getHouseholdId());
                    m.put("householdName", h.get().getName());
                    m.put("invitedBy", apodo(i.getHouseholdId(), i.getInvitedBy()));
                    m.put("expiresAt", i.getExpiresAt().toString());
                    return m;
                })
                .filter(m -> m != null)
                .collect(Collectors.toList());
        return new ResultDTO(lista);
    }

    /** Aceptar: por id (la que me llego por correo) o por codigo. Solo entonces se entra al hogar. */
    public ResultDTO aceptar(Long invitationId, String codigo) {
        try {
            Long yo = SecurityUtils.getAuthenticatedUserId();
            if (yo == null) return new ResultDTO(false, CODIGO_INVALIDO, 400);
            boolean porCodigo = codigo != null && !codigo.isBlank();
            if (porCodigo && bloqueado(yo)) {
                return new ResultDTO(false, "Demasiados intentos. Espera unos minutos y vuelve a intentarlo.", 429);
            }
            Optional<HouseholdInvitation> inv = porCodigo
                    ? invitaciones.findByCodeHash(huella(normalizar(codigo)))
                    : Optional.ofNullable(invitationId).flatMap(invitaciones::findById)
                            .filter(i -> yo.equals(i.getInvitedUserId()));
            LocalDateTime ahora = ahora();
            if (inv.isEmpty() || !vigente(inv.get(), ahora)
                    || hogares.findByIdAndActiveTrue(inv.get().getHouseholdId()).isEmpty()) {
                if (porCodigo) registrarFallo(yo);
                return new ResultDTO(false, porCodigo ? CODIGO_INVALIDO : "Invitation not found", porCodigo ? 400 : 404);
            }
            HouseholdInvitation i = inv.get();
            if (tieneHogarActivo(yo)) {
                return new ResultDTO(false, YA_TIENES_HOGAR, 400);
            }
            miembros.save(HouseholdMember.builder()
                    .householdId(i.getHouseholdId()).userId(yo).role("MEMBER").active(true).build());
            i.setStatus(HouseholdInvitation.ACEPTADA);
            i.setRespondedBy(yo);
            i.setRespondedAt(ahora);
            invitaciones.save(i);
            fallosPorPersona.remove(yo);
            log.info("Invitacion {} aceptada: nuevo miembro en el hogar {}", i.getId(), i.getHouseholdId());
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("householdId", i.getHouseholdId());
            return new ResultDTO(r);
        } catch (Exception e) {
            Transacciones.revertir();
            log.error("Error aceptando la invitacion: {}", e.getMessage(), e);
            return new ResultDTO(false, "Error accepting invitation", 500);
        }
    }

    /** Rechazar una invitacion por correo que me llego. */
    public ResultDTO rechazar(Long invitationId) {
        Long yo = SecurityUtils.getAuthenticatedUserId();
        Optional<HouseholdInvitation> inv = Optional.ofNullable(invitationId).flatMap(invitaciones::findById)
                .filter(i -> yo != null && yo.equals(i.getInvitedUserId()))
                .filter(i -> HouseholdInvitation.PENDIENTE.equals(i.getStatus()));
        if (inv.isEmpty()) return new ResultDTO(false, "Invitation not found", 404);
        HouseholdInvitation i = inv.get();
        i.setStatus(HouseholdInvitation.RECHAZADA);
        i.setRespondedBy(yo);
        i.setRespondedAt(ahora());
        invitaciones.save(i);
        return new ResultDTO(true, "Invitación rechazada", 0);
    }

    // ---------------------------------------------------------------- ayudas

    private boolean vigente(HouseholdInvitation i, LocalDateTime ahora) {
        return HouseholdInvitation.PENDIENTE.equals(i.getStatus()) && ahora.isBefore(i.getExpiresAt());
    }

    private boolean esDueno(Long householdId, Long yo) {
        if (yo == null || householdId == null) return false;
        if (hogares.findByIdAndActiveTrue(householdId).isEmpty()) return false;
        return miembros.findByHouseholdIdAndUserIdAndActiveTrue(householdId, yo)
                .map(m -> "OWNER".equals(m.getRole())).orElse(false);
    }

    private boolean tieneHogarActivo(Long userId) {
        return miembros.findByUserIdAndActiveTrue(userId).stream()
                .anyMatch(m -> hogares.findByIdAndActiveTrue(m.getHouseholdId()).isPresent());
    }

    private boolean yaTienePendiente(Long householdId, Long invitado) {
        LocalDateTime ahora = ahora();
        return invitaciones.findByInvitedUserIdAndStatus(invitado, HouseholdInvitation.PENDIENTE).stream()
                .anyMatch(i -> householdId.equals(i.getHouseholdId()) && ahora.isBefore(i.getExpiresAt()));
    }

    private String apodo(Long householdId, Long userId) {
        return miembros.findByHouseholdIdAndUserIdAndActiveTrue(householdId, userId)
                .map(HouseholdMember::getDisplayName).orElse(null);
    }

    private LocalDateTime ahora() {
        return LocalDateTime.now(reloj);
    }

    static String nuevoCodigo() {
        StringBuilder sb = new StringBuilder(LARGO);
        for (int i = 0; i < LARGO; i++) sb.append(ALFABETO.charAt(AZAR.nextInt(ALFABETO.length())));
        return sb.toString();
    }

    /** "abcd-2345 " -> "ABCD2345": se acepta como lo escriba la persona. */
    static String normalizar(String codigo) {
        return codigo.toUpperCase().replaceAll("[^A-Z0-9]", "");
    }

    static String huella(String codigo) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(codigo.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    private boolean bloqueado(Long yo) {
        Deque<Instant> fallos = fallosPorPersona.get(yo);
        if (fallos == null) return false;
        synchronized (fallos) {
            Instant limite = reloj.instant().minus(VENTANA_DE_FALLOS);
            while (!fallos.isEmpty() && fallos.peekFirst().isBefore(limite)) fallos.pollFirst();
            return fallos.size() >= FALLOS_PERMITIDOS;
        }
    }

    private void registrarFallo(Long yo) {
        Deque<Instant> fallos = fallosPorPersona.computeIfAbsent(yo, k -> new ArrayDeque<>());
        synchronized (fallos) {
            fallos.addLast(reloj.instant());
        }
    }
}
