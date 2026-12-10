package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.OperacionOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.response.OperacionOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.RequisitosPersonalResponseDto;
import edu.upb.optifacotry.service.CapacitacionRequeridaLineaService;
import edu.upb.optifacotry.service.OperacionOrdenService;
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
@RequestMapping("/api/v1/operaciones-orden")
public class OperacionOrdenController {

    private final OperacionOrdenService service;
    private final CapacitacionRequeridaLineaService requisitosPersonal;

    public OperacionOrdenController(OperacionOrdenService service, CapacitacionRequeridaLineaService requisitosPersonal) {
        this.service = service;
        this.requisitosPersonal = requisitosPersonal;
    }

    @GetMapping
    public PagedModel<OperacionOrdenResponseDto> findAll(@RequestParam(required = false) UUID ordenId,
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(ordenId, pageable));
    }

    @GetMapping("/{id}")
    public OperacionOrdenResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @GetMapping("/{id}/requisitos-personal")
    public RequisitosPersonalResponseDto consultarRequisitosPersonal(@PathVariable UUID id) {
        return requisitosPersonal.consultarPorOperacion(id);
    }

    @PostMapping
    public ResponseEntity<OperacionOrdenResponseDto> create(@Valid @RequestBody OperacionOrdenRequestDto request) {
        OperacionOrdenResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public OperacionOrdenResponseDto update(@PathVariable UUID id, @Valid @RequestBody OperacionOrdenRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
