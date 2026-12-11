package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.EstimacionReparacionRequestDto;
import edu.upb.optifacotry.repository.dto.request.ActualizarEstimacionReparacionRequestDto;
import edu.upb.optifacotry.repository.dto.response.EstimacionReparacionResponseDto;
import edu.upb.optifacotry.service.EstimacionReparacionService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;


@RestController
@RequestMapping("/api/v1/estimaciones-reparacion")
public class EstimacionReparacionController {

    private final EstimacionReparacionService service;

    public EstimacionReparacionController(EstimacionReparacionService service) {
        this.service = service;
    }

    @GetMapping
    public PagedModel<EstimacionReparacionResponseDto> findAll(@RequestParam(required = false) UUID intervencionId,
            @PageableDefault(size = 20, sort = "revision", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(service.findAll(intervencionId, pageable));
    }

    @GetMapping("/{id}")
    public EstimacionReparacionResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<EstimacionReparacionResponseDto> create(@Valid @RequestBody EstimacionReparacionRequestDto request) {
        EstimacionReparacionResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public EstimacionReparacionResponseDto update(@PathVariable UUID id, @Valid @RequestBody ActualizarEstimacionReparacionRequestDto request) {
        return service.update(id, request);
    }

}
