package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.PersonaRequestDto;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadPersonalResponseDto;
import edu.upb.optifacotry.repository.dto.response.PersonaResponseDto;
import edu.upb.optifacotry.service.DisponibilidadPersonalService;
import edu.upb.optifacotry.service.PersonaService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Instant;
import java.util.UUID;

import static org.springframework.http.HttpStatus.NO_CONTENT;

@RestController
@RequestMapping("/api/v1/personas")
public class PersonaController {

    private final PersonaService service;
    private final DisponibilidadPersonalService disponibilidad;

    public PersonaController(PersonaService service, DisponibilidadPersonalService disponibilidad) {
        this.service = service;
        this.disponibilidad = disponibilidad;
    }

    @GetMapping
    public PagedModel<PersonaResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/{id}")
    public PersonaResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @GetMapping("/{id}/disponibilidad")
    public DisponibilidadPersonalResponseDto consultarDisponibilidad(
            @PathVariable UUID id, @RequestParam Instant desde, @RequestParam Instant hasta) {
        return disponibilidad.consultar(id, desde, hasta);
    }

    @PostMapping
    public ResponseEntity<PersonaResponseDto> create(@Valid @RequestBody PersonaRequestDto request) {
        PersonaResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public PersonaResponseDto update(@PathVariable UUID id, @Valid @RequestBody PersonaRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
