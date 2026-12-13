package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.UUID;

public record HistorialDisponibilidadRetornoResponseDto(UUID id, UUID maquinaId, UUID evaluacionId,
        String evento, String estado, String motivo, UUID responsableId, Instant ocurridoEn) {}
