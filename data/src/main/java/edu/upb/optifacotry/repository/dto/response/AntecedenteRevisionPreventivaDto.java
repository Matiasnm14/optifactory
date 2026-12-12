package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AntecedenteRevisionPreventivaDto(
    UUID id,
    UUID planId,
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
