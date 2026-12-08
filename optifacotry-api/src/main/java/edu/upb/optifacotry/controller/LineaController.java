package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.LineaRequestDto;
import edu.upb.optifacotry.repository.dto.request.RequisitosPersonalRequestDto;
import edu.upb.optifacotry.repository.dto.response.LineaResponseDto;
import edu.upb.optifacotry.repository.dto.response.RequisitosPersonalResponseDto;
import edu.upb.optifacotry.service.CapacitacionRequeridaLineaService;
import edu.upb.optifacotry.service.LineaService;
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
@RequestMapping("/api/v1/lineas")
public class LineaController {

    private final LineaService service;
    private final CapacitacionRequeridaLineaService requisitosPersonal;

    public LineaController(LineaService service, CapacitacionRequeridaLineaService requisitosPersonal) {
        this.service = service;
        this.requisitosPersonal = requisitosPersonal;
    }

    @GetMapping
    public PagedModel<LineaResponseDto> findAll(@PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(pageable));
    }

    @GetMapping("/{id}")
    public LineaResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @GetMapping("/{id}/requisitos-personal")
    public RequisitosPersonalResponseDto consultarRequisitosPersonal(@PathVariable UUID id) {
        return requisitosPersonal.consultarPorLinea(id);
    }

    @PutMapping("/{id}/requisitos-personal")
    public RequisitosPersonalResponseDto actualizarRequisitosPersonal(
            @PathVariable UUID id, @Valid @RequestBody RequisitosPersonalRequestDto request) {
        return requisitosPersonal.actualizarPorLinea(id, request);
    }

    @PostMapping
    public ResponseEntity<LineaResponseDto> create(@Valid @RequestBody LineaRequestDto request) {
        LineaResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public LineaResponseDto update(@PathVariable UUID id, @Valid @RequestBody LineaRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
