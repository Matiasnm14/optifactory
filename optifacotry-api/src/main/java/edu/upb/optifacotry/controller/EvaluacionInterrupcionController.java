package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.EvaluacionInterrupcionRequestDto;
import edu.upb.optifacotry.repository.dto.response.EvaluacionInterrupcionResponseDto;
import edu.upb.optifacotry.service.EvaluacionInterrupcionService;
import edu.upb.optifacotry.repository.dto.request.CompararAlternativasRequestDto;
import edu.upb.optifacotry.repository.dto.response.ComparacionInterrupcionResponseDto;
import edu.upb.optifacotry.service.ComparacionInterrupcionService;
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
@RequestMapping("/api/v1/evaluaciones-interrupcion")
public class EvaluacionInterrupcionController {

    private final EvaluacionInterrupcionService service;

    private final ComparacionInterrupcionService comparaciones;

    public EvaluacionInterrupcionController(EvaluacionInterrupcionService service,
                                            ComparacionInterrupcionService comparaciones) {
        this.service = service;
        this.comparaciones = comparaciones;
    }

    @GetMapping("/contexto")
    public ComparacionInterrupcionResponseDto.Contexto contexto(@RequestParam UUID ordenId, @RequestParam UUID paradaId) {
        return comparaciones.consultarContexto(ordenId, paradaId);
    }

    @PostMapping("/comparaciones")
    public ResponseEntity<ComparacionInterrupcionResponseDto> comparar(
            @Valid @RequestBody CompararAlternativasRequestDto datos) {
        var resultado = comparaciones.comparar(datos);
        var url = ServletUriComponentsBuilder.fromCurrentRequestUri().replacePath(
                "/api/v1/evaluaciones-interrupcion/" + resultado.id() + "/comparacion").build().toUri();
        return ResponseEntity.created(url).body(resultado);
    }

    @GetMapping("/{id}/comparacion")
    public ComparacionInterrupcionResponseDto comparacion(@PathVariable UUID id) {
        return comparaciones.consultar(id);
    }

    @GetMapping
    public PagedModel<EvaluacionInterrupcionResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/{id}")
    public EvaluacionInterrupcionResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<EvaluacionInterrupcionResponseDto> create(@Valid @RequestBody EvaluacionInterrupcionRequestDto request) {
        EvaluacionInterrupcionResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public EvaluacionInterrupcionResponseDto update(@PathVariable UUID id, @Valid @RequestBody EvaluacionInterrupcionRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
