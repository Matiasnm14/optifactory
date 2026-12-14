package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.RecepcionRequestDto;
import edu.upb.optifacotry.repository.dto.response.RecepcionResponseDto;
import edu.upb.optifacotry.service.RecepcionService;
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
import tools.jackson.databind.JsonNode;

import java.util.UUID;

import static org.springframework.http.HttpStatus.NO_CONTENT;

@RestController
@RequestMapping("/api/v1/recepciones")
public class RecepcionController {

    private final RecepcionService service;

    public RecepcionController(RecepcionService service) {
        this.service = service;
    }

    @GetMapping
    public PagedModel<RecepcionResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/historicas-sin-area")
    public PagedModel<RecepcionResponseDto> historicasSinArea(
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.historicasSinArea(pageable));
    }

    @PutMapping("/{id}/area-historica")
    public RecepcionResponseDto asignarAreaHistorica(@PathVariable UUID id, @RequestBody AreaHistorica datos) {
        return service.asignarAreaHistorica(id, datos.areaId(), datos.justificacion());
    }

    public record AreaHistorica(UUID areaId, JsonNode justificacion) {}

    @GetMapping("/{id}")
    public RecepcionResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<RecepcionResponseDto> create(@Valid @RequestBody RecepcionRequestDto request) {
        RecepcionResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public RecepcionResponseDto update(@PathVariable UUID id, @Valid @RequestBody RecepcionRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
