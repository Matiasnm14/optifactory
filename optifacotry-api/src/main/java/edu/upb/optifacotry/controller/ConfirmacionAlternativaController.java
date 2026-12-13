package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.ConfirmarAplicacionAlternativaDto;
import edu.upb.optifacotry.repository.dto.response.PrevisualizacionAlternativaResponseDto;
import edu.upb.optifacotry.repository.dto.response.ResultadoAplicacionAlternativaDto;
import edu.upb.optifacotry.service.ConfirmacionAlternativaService;
import jakarta.validation.Valid;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/evaluaciones-interrupcion/{id}/aplicacion")
public class ConfirmacionAlternativaController {
    private final ConfirmacionAlternativaService servicio;

    public ConfirmacionAlternativaController(ConfirmacionAlternativaService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public ResponseEntity<ResultadoAplicacionAlternativaDto> consultar(@PathVariable UUID id) {
        return servicio.consultar(id).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/previsualizacion")
    public PrevisualizacionAlternativaResponseDto previsualizar(@PathVariable UUID id,
                                                                 @RequestParam(required = false) Instant inicioSolicitado) {
        return servicio.previsualizar(id, inicioSolicitado);
    }

    @PostMapping
    public ResponseEntity<?> aplicar(@PathVariable UUID id, @Valid @RequestBody ConfirmarAplicacionAlternativaDto datos) {
        try {
            var resultado = servicio.aplicar(id, datos.confirmacion(), datos.inicioSolicitado());
            return "APLICADA".equals(resultado.estado()) ? ResponseEntity.ok(resultado)
                    : ResponseEntity.status(HttpStatus.CONFLICT).body(resultado);
        } catch (DataAccessException | TransactionException ex) {
            var problema = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo confirmar la aplicación. Consulta el resultado registrado antes de reintentar.");
            problema.setProperty("pasos", List.of("PROGRAMACION", "RECURSOS"));
            return ResponseEntity.of(problema).build();
        }
    }
}
