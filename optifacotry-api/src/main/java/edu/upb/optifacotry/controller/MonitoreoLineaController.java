package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.response.EstadoLineaResponseDto;
import edu.upb.optifacotry.service.MonitoreoLineaService;
import edu.upb.optifacotry.service.RegistroEstadoLineaService;
import edu.upb.optifacotry.repository.dto.request.EstadoManualLineaRequestDto;
import edu.upb.optifacotry.repository.dto.response.EstadoOperativoResponseDto;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/lineas")
public class MonitoreoLineaController {
    private final MonitoreoLineaService service;
    private final RegistroEstadoLineaService registros;

    public MonitoreoLineaController(MonitoreoLineaService service, RegistroEstadoLineaService registros) {
        this.service = service;
        this.registros = registros;
    }

    @GetMapping("/estados")
    public PagedModel<EstadoLineaResponseDto> listar(
            @RequestParam(required = false) UUID areaId,
            @PageableDefault(size = 20, sort = {"nombre", "id"}) Pageable pageable) {
        return new PagedModel<>(service.listar(areaId, pageable));
    }

    @GetMapping("/{id}/estado")
    public EstadoLineaResponseDto detalle(@PathVariable UUID id) {
        return service.detalle(id);
    }

    @PostMapping("/{id}/estado")
    @ResponseStatus(HttpStatus.CREATED)
    public EstadoOperativoResponseDto registrar(@PathVariable UUID id, @Valid @RequestBody EstadoManualLineaRequestDto request) {
        return registros.registrar(id, request);
    }
}
