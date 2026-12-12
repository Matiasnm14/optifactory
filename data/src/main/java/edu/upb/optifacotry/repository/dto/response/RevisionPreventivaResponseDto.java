package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RevisionPreventivaResponseDto(
    UUID id,
    UUID planId,
    UUID maquinaId,
    String maquinaCodigo,
    String maquinaNombre,
    String claveVencimiento,
    String estado,
    String actividades,
    Instant vencimientoEn,
    BigDecimal lecturaObjetivo,
    UUID intervencionId,
    Instant inicioIndisponibilidad,
    Instant finIndisponibilidad,
    Boolean ventanaConfirmada,
    String resultado,
    Instant completadaEn,
    UUID responsableId
) {
}
