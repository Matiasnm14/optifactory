package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.ReservaMaterialRequestDto;
import edu.upb.optifacotry.repository.dto.response.ReservaMaterialResponseDto;
import edu.upb.optifacotry.service.ReservaMaterialService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reservas-materiales")
public class ReservaMaterialController {

    private final ReservaMaterialService service;

    public ReservaMaterialController(ReservaMaterialService service) {
        this.service = service;
    }

    @GetMapping
    public PagedModel<ReservaMaterialResponseDto> findAll(@RequestParam(required = false) UUID ordenId,
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(ordenId, pageable));
    }

    @GetMapping("/{id}")
    public ReservaMaterialResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<ReservaMaterialResponseDto> create(@Valid @RequestBody ReservaMaterialRequestDto request) {
        ReservaMaterialResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public ReservaMaterialResponseDto update(@PathVariable UUID id, @Valid @RequestBody ReservaMaterialRequestDto request) {
        return service.update(id, request);
    }

    public record Liberacion(String motivo) {}

    @PostMapping("/{id}/liberacion")
    public ReservaMaterialResponseDto liberar(@PathVariable UUID id, @RequestBody Liberacion solicitud) {
        return service.liberar(id, solicitud.motivo());
    }
}
