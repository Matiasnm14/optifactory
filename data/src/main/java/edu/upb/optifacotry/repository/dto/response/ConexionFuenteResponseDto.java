package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ConexionFuenteResponseDto(
        UUID fuenteId, String fuenteNombre, String comunicacion,
        Instant ultimaComunicacionValida, BigDecimal tiempoMaximoSilencioSegundos,
        List<Evento> eventos) {
    public record Evento(UUID id, String tipo, Instant ocurridoEn) { }
}
