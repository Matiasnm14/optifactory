package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.service.PorcionLoteService;
import edu.upb.optifacotry.service.PorcionLoteService.Paso;
import edu.upb.optifacotry.service.PorcionLoteService.Porcion;
import edu.upb.optifacotry.service.PorcionLoteService.TipoPaso;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class PorcionLoteController {
    private final PorcionLoteService service;

    public PorcionLoteController(PorcionLoteService service) {
        this.service = service;
    }

    @PostMapping("/lotes/{id}/porciones")
    @ResponseStatus(HttpStatus.CREATED)
    public Porcion crearRaiz(@PathVariable UUID id, @RequestBody CrearRaiz request) {
        return service.crearRaiz(id, request.cantidad());
    }

    @GetMapping("/porciones-lote/{id}")
    public Porcion consultar(@PathVariable UUID id) {
        return service.consultar(id);
    }

    @PostMapping("/porciones-lote/{id}/divisiones")
    @ResponseStatus(HttpStatus.CREATED)
    public List<Porcion> dividir(@PathVariable UUID id, @RequestBody Division request) {
        return service.dividir(id, request.cantidades());
    }

    @GetMapping("/porciones-lote/{id}/pasos")
    public List<Paso> historial(@PathVariable UUID id) {
        return service.historial(id);
    }

    @PostMapping("/porciones-lote/{id}/pasos")
    @ResponseStatus(HttpStatus.CREATED)
    public Paso registrarPaso(@PathVariable UUID id, @RequestBody NuevoPaso request) {
        return service.registrarPaso(id, request.operacionOrdenId(), request.tipo());
    }

    public record CrearRaiz(BigDecimal cantidad) {}
    public record Division(List<BigDecimal> cantidades) {}
    public record NuevoPaso(UUID operacionOrdenId, TipoPaso tipo) {}
}
