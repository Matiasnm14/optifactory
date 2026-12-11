package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.IntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.request.ActualizarAsignacionIntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.response.IntervencionResponseDto;
import edu.upb.optifacotry.repository.dto.response.PrevisionReparacionResponseDto;
import edu.upb.optifacotry.repository.dto.request.TrabajoIntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.response.TrabajoIntervencionResponseDto;
import edu.upb.optifacotry.repository.dto.request.CompletarIntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.response.CambioEstadoIntervencionResponseDto;
import edu.upb.optifacotry.repository.dto.response.HistorialEstadoIntervencionResponseDto;
import edu.upb.optifacotry.service.IntervencionService;
import edu.upb.optifacotry.service.PrevisionReparacionService;
import edu.upb.optifacotry.service.TrabajoIntervencionService;
import edu.upb.optifacotry.service.CambioEstadoIntervencionService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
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
@RequestMapping("/api/v1/intervenciones")
public class IntervencionController {

    private final IntervencionService service;
    private final TrabajoIntervencionService trabajos;
    private final CambioEstadoIntervencionService cambios;
    private final PrevisionReparacionService previsiones;

    public IntervencionController(IntervencionService service, TrabajoIntervencionService trabajos,
                                  CambioEstadoIntervencionService cambios, PrevisionReparacionService previsiones) {
        this.service = service;
        this.trabajos = trabajos;
        this.cambios = cambios;
        this.previsiones = previsiones;
    }

    @PostMapping("/{id}/esperar")
    public CambioEstadoIntervencionResponseDto esperar(@PathVariable UUID id) {
        return cambios.esperar(id);
    }

    @PostMapping("/{id}/reanudar")
    public CambioEstadoIntervencionResponseDto reanudar(@PathVariable UUID id) {
        return cambios.reanudar(id);
    }

    @PostMapping("/{id}/completar")
    public CambioEstadoIntervencionResponseDto completar(@PathVariable UUID id,
            @Valid @RequestBody CompletarIntervencionRequestDto request) {
        return cambios.completar(id, request);
    }

    @GetMapping("/previsiones-reparacion")
    public PagedModel<PrevisionReparacionResponseDto> previsiones(@PageableDefault(size = 20) Pageable pageable) {
        return new PagedModel<>(previsiones.listar(pageable));
    }

    @GetMapping("/{id}/historial-estados")
    public PagedModel<HistorialEstadoIntervencionResponseDto> historialEstados(@PathVariable UUID id,
            @PageableDefault(size = 20, sort = "cambiadoEn", direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(cambios.historial(id, pageable));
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
    public IntervencionResponseDto update(@PathVariable UUID id, @Valid @RequestBody ActualizarAsignacionIntervencionRequestDto request) {
        return service.update(id, request);
    }
}
