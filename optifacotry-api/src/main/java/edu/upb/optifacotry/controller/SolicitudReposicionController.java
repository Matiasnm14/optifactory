package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.DecisionReposicionRequestDto;
import edu.upb.optifacotry.repository.dto.request.SolicitudReposicionRequestDto;
import edu.upb.optifacotry.repository.dto.response.SolicitudReposicionResponseDto;
import edu.upb.optifacotry.service.SolicitudReposicionService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/solicitudes-reposicion")
public class SolicitudReposicionController {

    private final SolicitudReposicionService service;

    public SolicitudReposicionController(SolicitudReposicionService service) {
        this.service = service;
    }

    @GetMapping
    public PagedModel<SolicitudReposicionResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/{id}")
    public SolicitudReposicionResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<SolicitudReposicionResponseDto> create(@Valid @RequestBody SolicitudReposicionRequestDto request) {
        SolicitudReposicionResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PostMapping("/{id}/decision")
    public SolicitudReposicionResponseDto decidir(@PathVariable UUID id,
                                                  @Valid @RequestBody DecisionReposicionRequestDto request) {
        return service.decidir(id, request);
    }
}
