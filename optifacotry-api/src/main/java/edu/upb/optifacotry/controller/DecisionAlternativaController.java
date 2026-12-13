package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.AprobarAlternativaRequestDto;
import edu.upb.optifacotry.repository.dto.response.DecisionAlternativaResponseDto;
import edu.upb.optifacotry.service.DecisionAlternativaService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/evaluaciones-interrupcion/{id}/decision")
public class DecisionAlternativaController {
    private final DecisionAlternativaService service;

    public DecisionAlternativaController(DecisionAlternativaService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<DecisionAlternativaResponseDto> consultar(@PathVariable UUID id) {
        return service.consultar(id).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping
    public DecisionAlternativaResponseDto aprobar(@PathVariable UUID id, @Valid @RequestBody AprobarAlternativaRequestDto datos) {
        return service.aprobar(id, datos);
    }
}
