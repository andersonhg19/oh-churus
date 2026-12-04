package com.ohchurus.budget.controller;

import com.ohchurus.budget.dto.input.BolsaDelMesDTO;
import com.ohchurus.budget.dto.output.ResultDTO;
import com.ohchurus.budget.service.impl.BolsaDelMesService;
import com.ohchurus.budget.util.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ola 7.13: la plata por separar de UN mes ("hubo fiesta", "no aplica").
 * Quien pide sale del token.
 */
@RestController
@RequestMapping("/v1/scheduled/provision-month")
public class BolsaDelMesController {

    private final BolsaDelMesService bolsas;

    public BolsaDelMesController(BolsaDelMesService bolsas) {
        this.bolsas = bolsas;
    }

    @PostMapping(value = "/set", produces = "application/json")
    public ResponseEntity<ResultDTO> ajustar(@Valid @RequestBody BolsaDelMesDTO dto) {
        return ResponseEntity.ok(bolsas.ajustar(SecurityUtils.getAuthenticatedUserId(), dto));
    }

    @PostMapping(value = "/undo", produces = "application/json")
    public ResponseEntity<ResultDTO> deshacer(@Valid @RequestBody BolsaDelMesDTO dto) {
        return ResponseEntity.ok(bolsas.deshacer(SecurityUtils.getAuthenticatedUserId(), dto));
    }
}
