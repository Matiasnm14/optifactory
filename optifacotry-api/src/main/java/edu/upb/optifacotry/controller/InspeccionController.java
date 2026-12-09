package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.InspeccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.MuestraInspeccionRequestDto;
import edu.upb.optifacotry.repository.dto.response.DetalleInspeccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.EvaluacionInspeccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.InspeccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.MuestraInspeccionResponseDto;
import edu.upb.optifacotry.service.EvaluacionInspeccionService;
import edu.upb.optifacotry.service.InspeccionService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

import static org.springframework.http.HttpStatus.NO_CONTENT;

@RestController
@RequestMapping("/api/v1/inspecciones")
public class InspeccionController {

    private final InspeccionService service;
    private final EvaluacionInspeccionService evaluaciones;

    public InspeccionController(InspeccionService service, EvaluacionInspeccionService evaluaciones) {
        this.service = service;
        this.evaluaciones = evaluaciones;
    }

    @GetMapping
    public PagedModel<InspeccionResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/{id}")
    public DetalleInspeccionResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @GetMapping("/{id}/evaluacion")
    public EvaluacionInspeccionResponseDto consultarEvaluacion(@PathVariable UUID id) {
        return evaluaciones.consultar(id);
    }

    @PostMapping("/{id}/aprobar")
    public EvaluacionInspeccionResponseDto aprobar(@PathVariable UUID id) {
        return evaluaciones.aprobar(id);
    }

    @PostMapping("/{id}/muestras")
    public ResponseEntity<MuestraInspeccionResponseDto> registrarMuestra(
            @PathVariable UUID id, @Valid @RequestBody MuestraInspeccionRequestDto request) {
        var muestra = service.registrarMuestra(id, request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(muestra.id().toString()).build().toUri()).body(muestra);
    }

    @GetMapping("/{id}/muestras/{muestraId}")
    public MuestraInspeccionResponseDto consultarMuestra(@PathVariable UUID id, @PathVariable UUID muestraId) {
        return service.consultarMuestra(id, muestraId);
    }

    @PostMapping
    public ResponseEntity<InspeccionResponseDto> create(@Valid @RequestBody InspeccionRequestDto request) {
        InspeccionResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public InspeccionResponseDto update(@PathVariable UUID id, @Valid @RequestBody InspeccionRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
