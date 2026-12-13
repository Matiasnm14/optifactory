package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.response.ExistenciaInventarioResponseDto;
import edu.upb.optifacotry.repository.entity.UsoInventario;
import edu.upb.optifacotry.service.ConsultaExistenciasService;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/existencias-inventario")
public class ExistenciaInventarioController {
    private final ConsultaExistenciasService servicio;

    public ExistenciaInventarioController(ConsultaExistenciasService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public PagedModel<ExistenciaInventarioResponseDto> listar(@RequestParam(required = false) UUID articuloId,
            @RequestParam(required = false) UUID almacenId, @RequestParam(required = false) UUID loteId,
            @RequestParam(defaultValue = "false") boolean ocultarEnCero,
            @RequestParam(defaultValue = "RESERVA") UsoInventario uso,
            @PageableDefault(size = 20) Pageable pageable) {
        return new PagedModel<>(servicio.listar(articuloId, almacenId, loteId, ocultarEnCero, uso, pageable));
    }
}
