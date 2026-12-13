package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.RetornoServicioRequestDto;
import edu.upb.optifacotry.repository.dto.response.RetornoServicioResponseDto;
import edu.upb.optifacotry.service.RetornoServicioService;
import edu.upb.optifacotry.service.EvaluacionRetornoService;
import edu.upb.optifacotry.service.DecisionRetornoService;
import edu.upb.optifacotry.repository.dto.request.DecidirRetornoRequestDto;
import edu.upb.optifacotry.repository.dto.response.DecisionRetornoResponseDto;
import edu.upb.optifacotry.repository.dto.request.RegistrarEvaluacionRetornoRequestDto;
import edu.upb.optifacotry.repository.dto.response.EvaluacionRetornoResponseDto;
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
@RequestMapping("/api/v1/retornos-servicio")
public class RetornoServicioController {

    private final RetornoServicioService service;
    private final EvaluacionRetornoService evaluaciones;
    private final DecisionRetornoService decisiones;

    public RetornoServicioController(RetornoServicioService service, EvaluacionRetornoService evaluaciones,
            DecisionRetornoService decisiones) {
        this.service = service;
        this.evaluaciones = evaluaciones;
        this.decisiones = decisiones;
    }

    @PostMapping("/evaluaciones")
    public ResponseEntity<EvaluacionRetornoResponseDto> registrarEvaluacion(
            @Valid @RequestBody RegistrarEvaluacionRetornoRequestDto request) {
        var respuesta = evaluaciones.registrar(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(respuesta.id().toString()).build().toUri()).body(respuesta);
    }

    @PostMapping("/evaluaciones/{id}/decision")
    public DecisionRetornoResponseDto decidir(@PathVariable UUID id, @Valid @RequestBody DecidirRetornoRequestDto request) {
        return decisiones.decidir(id, request);
    }

    @GetMapping("/evaluaciones/{id}")
    public EvaluacionRetornoResponseDto obtenerEvaluacion(@PathVariable UUID id) {
        return evaluaciones.obtener(id);
    }

    @GetMapping
    public PagedModel<RetornoServicioResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/{id}")
    public RetornoServicioResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping
    public ResponseEntity<RetornoServicioResponseDto> create(@Valid @RequestBody RetornoServicioRequestDto request) {
        RetornoServicioResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public RetornoServicioResponseDto update(@PathVariable UUID id, @Valid @RequestBody RetornoServicioRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
