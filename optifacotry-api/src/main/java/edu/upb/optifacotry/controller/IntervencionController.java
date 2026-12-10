package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.IntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.response.IntervencionResponseDto;
import edu.upb.optifacotry.repository.dto.request.TrabajoIntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.response.TrabajoIntervencionResponseDto;
import edu.upb.optifacotry.service.IntervencionService;
import edu.upb.optifacotry.service.TrabajoIntervencionService;
import jakarta.validation.Valid;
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
@RequestMapping("/api/v1/intervenciones")
public class IntervencionController {

    private final IntervencionService service;
    private final TrabajoIntervencionService trabajos;

    public IntervencionController(IntervencionService service, TrabajoIntervencionService trabajos) {
        this.service = service;
        this.trabajos = trabajos;
    }

    @PostMapping("/{id}/trabajos")
    public TrabajoIntervencionResponseDto registrarTrabajo(@PathVariable UUID id,
            @Valid @RequestBody TrabajoIntervencionRequestDto request) {
        return trabajos.registrar(id, request);
    }

    @GetMapping("/{id}/trabajos")
    public PagedModel<TrabajoIntervencionResponseDto> listarTrabajos(@PathVariable UUID id,
            @PageableDefault(size = 20, sort = "registradoEn", direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(trabajos.listar(id, pageable));
    }

    @GetMapping
    public PagedModel<IntervencionResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/{id}")
    public IntervencionResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<IntervencionResponseDto> create(@Valid @RequestBody IntervencionRequestDto request) {
        IntervencionResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public IntervencionResponseDto update(@PathVariable UUID id, @Valid @RequestBody IntervencionRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
