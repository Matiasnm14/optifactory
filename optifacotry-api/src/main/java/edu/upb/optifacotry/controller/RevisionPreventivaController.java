package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.CompletarRevisionPreventivaRequestDto;
import edu.upb.optifacotry.repository.dto.request.VentanaPreventivaRequestDto;
import edu.upb.optifacotry.repository.dto.response.EvaluacionPreventivaResponseDto;
import edu.upb.optifacotry.repository.dto.response.RevisionPreventivaResponseDto;
import edu.upb.optifacotry.repository.dto.response.VentanaMantenimientoDto;
import edu.upb.optifacotry.service.RevisionPreventivaService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/revisiones-preventivas")
public class RevisionPreventivaController {

    private final RevisionPreventivaService service;

    public RevisionPreventivaController(RevisionPreventivaService service) {
        this.service = service;
    }

    @GetMapping
    public PagedModel<RevisionPreventivaResponseDto> findAll(
            @RequestParam(required = false) String estado,
            @RequestParam(required = false) UUID maquinaId,
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(estado, maquinaId, pageable));
    }

    @GetMapping("/ventanas")
    public List<VentanaMantenimientoDto> ventanas(@RequestParam Instant desde, @RequestParam Instant hasta) {
        return service.ventanas(desde, hasta);
    }

    @GetMapping("/{id}")
    public RevisionPreventivaResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @PostMapping("/evaluar")
    public EvaluacionPreventivaResponseDto evaluar(@RequestParam(required = false) UUID maquinaId) {
        return service.evaluar(maquinaId);
    }

    @PutMapping("/{id}/ventana")
    public RevisionPreventivaResponseDto registrarVentana(@PathVariable UUID id,
            @Valid @RequestBody VentanaPreventivaRequestDto request) {
        return service.registrarVentana(id, request);
    }

    @PostMapping("/{id}/completar")
    public RevisionPreventivaResponseDto completar(@PathVariable UUID id,
            @Valid @RequestBody CompletarRevisionPreventivaRequestDto request) {
        return service.completar(id, request);
    }
}
