package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.EnviarOrdenSimuladaRequestDto;
import edu.upb.optifacotry.repository.dto.request.PrepararOrdenSimuladaRequestDto;
import edu.upb.optifacotry.repository.dto.response.EnvioOrdenSimuladaResponseDto;
import edu.upb.optifacotry.repository.dto.response.MaquinaSimuladaResponseDto;
import edu.upb.optifacotry.service.OrdenSimuladaService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/integracion/simulada/ordenes")
public class OrdenSimuladaController {
    private final OrdenSimuladaService service;

    public OrdenSimuladaController(OrdenSimuladaService service) {
        this.service = service;
    }

    @GetMapping("/maquinas")
    public List<MaquinaSimuladaResponseDto> maquinasDisponibles() {
        return service.maquinasDisponibles();
    }

    @GetMapping("/maquinas/{maquinaId}")
    public List<EnvioOrdenSimuladaResponseDto> historial(@PathVariable UUID maquinaId) {
        return service.historial(maquinaId);
    }

    @PostMapping
    public ResponseEntity<EnvioOrdenSimuladaResponseDto> preparar(@Valid @RequestBody PrepararOrdenSimuladaRequestDto datos) {
        var respuesta = service.preparar(datos);
        var uri = ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(respuesta.id().toString()).build().toUri();
        return ResponseEntity.created(uri).body(respuesta);
    }

    @PostMapping("/{id}/enviar")
    public EnvioOrdenSimuladaResponseDto enviar(@PathVariable UUID id,
            @Valid @RequestBody EnviarOrdenSimuladaRequestDto datos) {
        return service.enviar(id, datos);
    }

    @GetMapping("/{id}")
    public EnvioOrdenSimuladaResponseDto consultar(@PathVariable UUID id) {
        return service.consultar(id);
    }
}
