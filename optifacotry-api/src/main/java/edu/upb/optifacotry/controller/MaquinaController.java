package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.MaquinaRequestDto;
import edu.upb.optifacotry.repository.dto.response.MaquinaResponseDto;
import edu.upb.optifacotry.repository.dto.response.FichaMaquinaResponseDto;
import edu.upb.optifacotry.repository.dto.response.AntecedenteParadaDto;
import edu.upb.optifacotry.repository.dto.response.AntecedenteIntervencionDto;
import edu.upb.optifacotry.repository.dto.response.AntecedenteRevisionPreventivaDto;
import edu.upb.optifacotry.service.MaquinaService;
import edu.upb.optifacotry.service.DisponibilidadRetornoService;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadRetornoResponseDto;
import edu.upb.optifacotry.repository.dto.response.HistorialDisponibilidadRetornoResponseDto;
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

import java.util.UUID;

import static org.springframework.http.HttpStatus.NO_CONTENT;

@RestController
@RequestMapping("/api/v1/maquinas")
public class MaquinaController {

    private final MaquinaService service;
    private final DisponibilidadRetornoService disponibilidad;

    public MaquinaController(MaquinaService service, DisponibilidadRetornoService disponibilidad) {
        this.service = service;
        this.disponibilidad = disponibilidad;
    }

    @GetMapping("/disponibilidad-retorno")
    public PagedModel<DisponibilidadRetornoResponseDto> disponibilidad(@PageableDefault(size = 20) Pageable pageable) {
        return new PagedModel<>(disponibilidad.listar(pageable));
    }

    @GetMapping("/{id}/disponibilidad-retorno/historial")
    public PagedModel<HistorialDisponibilidadRetornoResponseDto> historialDisponibilidad(@PathVariable UUID id,
            @PageableDefault(size = 20) Pageable pageable) {
        return new PagedModel<>(disponibilidad.historial(id, pageable));
    }

    @GetMapping
    public PagedModel<MaquinaResponseDto> findAll(@RequestParam(required = false) String buscar,
                                                  @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.buscar(buscar, pageable));
    }

    @GetMapping("/{id}/ficha")
    public FichaMaquinaResponseDto ficha(@PathVariable UUID id) {
        return service.ficha(id);
    }

    @GetMapping("/{id}/antecedentes/paradas")
    public PagedModel<AntecedenteParadaDto> antecedentesParadas(@PathVariable UUID id,
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.antecedentesParadas(id, pageable));
    }

    @GetMapping("/{id}/antecedentes/intervenciones")
    public PagedModel<AntecedenteIntervencionDto> antecedentesIntervenciones(@PathVariable UUID id,
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.antecedentesIntervenciones(id, pageable));
    }

    @GetMapping("/{id}/antecedentes/revisiones-preventivas")
    public PagedModel<AntecedenteRevisionPreventivaDto> antecedentesRevisionesPreventivas(@PathVariable UUID id,
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.antecedentesRevisionesPreventivas(id, pageable));
    }

    @GetMapping("/{id}")
    public MaquinaResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<MaquinaResponseDto> create(@Valid @RequestBody MaquinaRequestDto request) {
        MaquinaResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public MaquinaResponseDto update(@PathVariable UUID id, @Valid @RequestBody MaquinaRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
