package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.AsignacionPersonalRequestDto;
import edu.upb.optifacotry.repository.dto.response.AsignacionPersonalResponseDto;
import edu.upb.optifacotry.repository.dto.response.ConflictosAsignacionPersonalResponseDto;
import edu.upb.optifacotry.repository.dto.response.RegistroAsignacionPersonalResponseDto;
import edu.upb.optifacotry.service.AsignacionPersonalService;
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
@RequestMapping("/api/v1/asignaciones-personal")
public class AsignacionPersonalController {

    private final AsignacionPersonalService service;

    public AsignacionPersonalController(AsignacionPersonalService service) {
        this.service = service;
    }

    @GetMapping
    public PagedModel<AsignacionPersonalResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/{id}")
    public AsignacionPersonalResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping("/conflictos")
    public ConflictosAsignacionPersonalResponseDto evaluar(@Valid @RequestBody AsignacionPersonalRequestDto request) {
        return service.evaluar(request);
    }

    @PostMapping
    public ResponseEntity<RegistroAsignacionPersonalResponseDto> create(
            @Valid @RequestBody AsignacionPersonalRequestDto request) {
        var response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.asignacion().id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public AsignacionPersonalResponseDto update(@PathVariable UUID id, @RequestBody AsignacionPersonalRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
