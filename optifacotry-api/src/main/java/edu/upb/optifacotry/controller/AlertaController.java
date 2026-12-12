package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.AlertaRequestDto;
import edu.upb.optifacotry.repository.dto.response.AlertaResponseDto;
import edu.upb.optifacotry.repository.dto.response.AccionAlertaResponseDto;
import edu.upb.optifacotry.service.AlertaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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
@RequestMapping("/api/v1/alertas")
public class AlertaController {

    private final AlertaService service;

    public AlertaController(AlertaService service) {
        this.service = service;
    }

    @GetMapping
    public PagedModel<AlertaResponseDto> findAll(
            @PageableDefault(sort = {"creadaEn", "id"}, direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/{id}")
    public AlertaResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping("/{id}/reconocer")
    public AlertaResponseDto reconocer(@PathVariable UUID id) {
        return service.reconocer(id);
    }

    @GetMapping("/{id}/acciones")
    public PagedModel<AccionAlertaResponseDto> historial(@PathVariable UUID id,
            @PageableDefault(sort = {"realizadaEn", "id"}, direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(service.historial(id, pageable));
    }

    @PostMapping("/{id}/acciones")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public AccionAlertaResponseDto registrar(@PathVariable UUID id, @Valid @RequestBody RegistrarAccion datos) {
        return service.registrarAccion(id, datos.descripcion());
    }

    @PostMapping("/{id}/cerrar")
    public AlertaResponseDto cerrar(@PathVariable UUID id, @Valid @RequestBody CerrarAlerta datos) {
        return service.cerrar(id, datos.resultado());
    }

    public record RegistrarAccion(@NotBlank @Size(max = 2000) String descripcion) {
    }

    public record CerrarAlerta(@NotBlank @Size(max = 2000) String resultado) {
    }

    @PostMapping
    public ResponseEntity<AlertaResponseDto> create(@Valid @RequestBody AlertaRequestDto request) {
        AlertaResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public AlertaResponseDto update(@PathVariable UUID id, @Valid @RequestBody AlertaRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
