package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.LoteRequestDto;
import edu.upb.optifacotry.repository.dto.response.LoteResponseDto;
import edu.upb.optifacotry.repository.dto.response.TrazabilidadLoteResponseDto;
import edu.upb.optifacotry.repository.repos.LoteRepository;
import edu.upb.optifacotry.service.LoteService;
import edu.upb.optifacotry.service.TrazabilidadLoteService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.RequestParam;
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
@RequestMapping("/api/v1/lotes")
public class LoteController {

    private final LoteService service;

    private final TrazabilidadLoteService trazabilidad;

    public LoteController(LoteService service, TrazabilidadLoteService trazabilidad) {
        this.trazabilidad = trazabilidad;
        this.service = service;
    }

    @GetMapping
    public PagedModel<LoteResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/selector")
    public PagedModel<LoteRepository.Opcion> opciones(@RequestParam(defaultValue = "") String texto,
                                                      @PageableDefault(size = 25) Pageable pageable) {
        var pagina = PageRequest.of(pageable.getPageNumber(), Math.min(100, pageable.getPageSize()));
        return new PagedModel<>(service.opciones(texto, pagina));
    }

    @GetMapping("/{id}")
    public LoteResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @GetMapping("/{id}/trazabilidad")
    public TrazabilidadLoteResponseDto trazabilidad(@PathVariable UUID id) {
        return trazabilidad.consultar(id);
    }

    @PostMapping
    public ResponseEntity<LoteResponseDto> create(@Valid @RequestBody LoteRequestDto request) {
        LoteResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public LoteResponseDto update(@PathVariable UUID id, @Valid @RequestBody LoteRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
