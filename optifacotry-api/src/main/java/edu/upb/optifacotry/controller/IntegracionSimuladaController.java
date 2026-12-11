package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.DatoSimuladoRequestDto;
import edu.upb.optifacotry.repository.dto.response.DatoSimuladoResponseDto;
import edu.upb.optifacotry.repository.dto.response.ConexionFuenteResponseDto;
import edu.upb.optifacotry.repository.dto.response.MaquinaSimuladaResponseDto;
import edu.upb.optifacotry.service.IntegracionSimuladaService;
import edu.upb.optifacotry.service.ComunicacionFuenteService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/integracion/simulada")
public class IntegracionSimuladaController {
    private final IntegracionSimuladaService service;
    private final ComunicacionFuenteService comunicacion;

    public IntegracionSimuladaController(IntegracionSimuladaService service, ComunicacionFuenteService comunicacion) {
        this.service = service;
        this.comunicacion = comunicacion;
    }

    @GetMapping("/maquinas")
    public List<MaquinaSimuladaResponseDto> maquinasDisponibles() {
        return service.maquinasDisponibles();
    }

    @PostMapping("/mensajes")
    public ResponseEntity<DatoSimuladoResponseDto> recibir(@RequestBody DatoSimuladoRequestDto dato) {
        var respuesta = service.recibir(dato);
        return ResponseEntity.status(respuesta.valido() ? 201 : 422).body(respuesta);
    }

    @GetMapping("/maquinas/{maquinaId}/mensajes")
    public List<DatoSimuladoResponseDto> historial(@PathVariable UUID maquinaId) {
        return service.historial(maquinaId);
    }

    @GetMapping("/maquinas/{maquinaId}/ultimo-valor")
    public DatoSimuladoResponseDto ultimoValor(@PathVariable UUID maquinaId, @RequestParam String variable) {
        return service.ultimoValido(maquinaId, variable);
    }
    @GetMapping("/maquinas/{maquinaId}/conexion")
    public ConexionFuenteResponseDto conexion(@PathVariable UUID maquinaId) {
        return comunicacion.consultar(maquinaId);
    }
}
