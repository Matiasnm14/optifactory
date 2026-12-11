package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.CorreccionProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.HabilitacionCorreccionCerradaRequestDto;
import edu.upb.optifacotry.repository.dto.response.ContextoCorreccionProduccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.CorreccionProduccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.HabilitacionCorreccionCerradaResponseDto;
import edu.upb.optifacotry.repository.entity.TipoOrigenCorreccionProduccion;
import edu.upb.optifacotry.service.CorreccionProduccionService;
import edu.upb.optifacotry.service.HabilitacionCorreccionCerradaService;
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

import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.NO_CONTENT;

@RestController
@RequestMapping("/api/v1/correcciones-produccion")
public class CorreccionProduccionController {

    private final CorreccionProduccionService service;
    private final HabilitacionCorreccionCerradaService habilitaciones;

    public CorreccionProduccionController(CorreccionProduccionService service,
                                          HabilitacionCorreccionCerradaService habilitaciones) {
        this.service = service;
        this.habilitaciones = habilitaciones;
    }

    @GetMapping("/contexto")
    public ContextoCorreccionProduccionResponseDto contexto(@RequestParam TipoOrigenCorreccionProduccion tipoOrigen,
                                                           @RequestParam UUID origenId) {
        return service.contexto(tipoOrigen, origenId);
    }

    @GetMapping("/habilitaciones-orden-cerrada")
    public PagedModel<HabilitacionCorreccionCerradaResponseDto> listarHabilitaciones(
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(habilitaciones.listar(pageable));
    }

    @PostMapping("/habilitaciones-orden-cerrada")
    @ResponseStatus(CREATED)
    public HabilitacionCorreccionCerradaResponseDto otorgarHabilitacion(
            @Valid @RequestBody HabilitacionCorreccionCerradaRequestDto request) {
        return habilitaciones.otorgar(request);
    }

    @DeleteMapping("/habilitaciones-orden-cerrada/{id}")
    @ResponseStatus(NO_CONTENT)
    public void retirarHabilitacion(@PathVariable UUID id) {
        habilitaciones.retirar(id);
    }

    @GetMapping
    public PagedModel<CorreccionProduccionResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/{id}")
    public CorreccionProduccionResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<CorreccionProduccionResponseDto> create(@Valid @RequestBody CorreccionProduccionRequestDto request) {
        CorreccionProduccionResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public CorreccionProduccionResponseDto update(@PathVariable UUID id) {
        return service.update(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
