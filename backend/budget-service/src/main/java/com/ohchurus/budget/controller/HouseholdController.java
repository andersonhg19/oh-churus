package com.ohchurus.budget.controller;

import com.ohchurus.budget.dto.input.CrearHogarDTO;
import com.ohchurus.budget.dto.input.HogarDTO;
import com.ohchurus.budget.dto.input.HogarPorUsuarioDTO;
import com.ohchurus.budget.dto.input.InvitacionRespuestaDTO;
import com.ohchurus.budget.dto.input.InvitacionPorCorreoDTO;
import com.ohchurus.budget.dto.input.MiembroHogarDTO;
import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.service.impl.HouseholdServiceImpl;
import com.ohchurus.budget.service.impl.InvitacionesAlHogarService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/household")
public class HouseholdController {

    /*
     * De aqui en adelante, el userId sale del token.
     *
     * Antes llegaba en el cuerpo de la peticion, o sea que lo decidia el
     * cliente: bastaba con cambiar un numero para pedir el panel, los
     * movimientos o el Excel de otra persona. Se ignora lo que venga en el
     * cuerpo —el frontend puede seguir mandandolo— y manda el token.
     */

    private final HouseholdServiceImpl householdService;
    private final InvitacionesAlHogarService invitaciones;

    public HouseholdController(HouseholdServiceImpl householdService, InvitacionesAlHogarService invitaciones) {
        this.householdService = householdService;
        this.invitaciones = invitaciones;
    }

    @PostMapping(value = "/create", produces = "application/json")
    public ResponseEntity<ResultDTO> create(@Valid @RequestBody CrearHogarDTO body) {
        Long userId = com.ohchurus.budget.util.SecurityUtils.getAuthenticatedUserId();   // el dueno es quien lo crea
        return ResponseEntity.ok(householdService.create(body.getName(), userId));
    }

    /* Invitar por correo. El id del invitado lo resuelve el servidor: la
       pantalla pedia el id de fila de la base de datos y nadie conoce el suyo.
       (Auditoria 2026-12-05: se retiro /add-member, que metia a alguien por su
       id de fila sin pasar por el correo; ninguna pantalla lo usaba.) */
    @PostMapping(value = "/invite", produces = "application/json")
    public ResponseEntity<ResultDTO> invite(@Valid @RequestBody InvitacionPorCorreoDTO body) {
        /* Desde la ola de las tiendas, invitar deja una invitacion PENDIENTE
           que la persona acepta o rechaza: ya no la mete directo. */
        return ResponseEntity.ok(invitaciones.invitarPorCorreo(body.getHouseholdId(), body.getEmail()));
    }

    /* Un codigo para compartir por fuera (WhatsApp, en persona). Solo el OWNER. */
    @PostMapping(value = "/invitations/code", produces = "application/json")
    public ResponseEntity<ResultDTO> crearCodigo(@Valid @RequestBody HogarDTO body) {
        return ResponseEntity.ok(invitaciones.crearCodigo(body.getHouseholdId()));
    }

    /* Las invitaciones por correo que me esperan. Sin cuerpo util: soy yo, por el token. */
    @PostMapping(value = "/invitations/mine", produces = "application/json")
    public ResponseEntity<ResultDTO> misInvitaciones() {
        return ResponseEntity.ok(invitaciones.misInvitaciones());
    }

    /* Aceptar: la invitacion que me llego (invitationId) o un codigo (code). */
    @PostMapping(value = "/invitations/accept", produces = "application/json")
    public ResponseEntity<ResultDTO> aceptar(@Valid @RequestBody InvitacionRespuestaDTO body) {
        return ResponseEntity.ok(invitaciones.aceptar(body.getInvitationId(), body.getCode()));
    }

    @PostMapping(value = "/invitations/decline", produces = "application/json")
    public ResponseEntity<ResultDTO> rechazar(@Valid @RequestBody InvitacionRespuestaDTO body) {
        return ResponseEntity.ok(invitaciones.rechazar(body.getInvitationId()));
    }

    /* En remove-member y display-name el userId del cuerpo es el MIEMBRO
       objetivo, no quien llama. Quien llama sale del token y el servicio exige
       que sea el OWNER (o el propio miembro, para su apodo). */
    @PostMapping(value = "/remove-member", produces = "application/json")
    public ResponseEntity<ResultDTO> removeMember(@Valid @RequestBody MiembroHogarDTO body) {
        return ResponseEntity.ok(householdService.removeMember(body.getHouseholdId(), body.getUserId()));
    }

    /* El apodo de un miembro ("Samy"). Lo puede poner el OWNER o el propio
       miembro; ver HouseholdServiceImpl.ponerApodo. */
    @PostMapping(value = "/display-name", produces = "application/json")
    public ResponseEntity<ResultDTO> displayName(@Valid @RequestBody MiembroHogarDTO body) {
        return ResponseEntity.ok(householdService.ponerApodo(body.getHouseholdId(), body.getUserId(),
                body.getDisplayName()));
    }

    @PostMapping(value = "/by-user", produces = "application/json")
    public ResponseEntity<ResultDTO> getByUser(@Valid @RequestBody HogarPorUsuarioDTO body) {
        Long userId = com.ohchurus.budget.util.SecurityUtils.getAuthenticatedUserId();
        return ResponseEntity.ok(householdService.getByUser(userId));
    }
}
