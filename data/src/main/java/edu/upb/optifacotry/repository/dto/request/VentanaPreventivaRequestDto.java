package edu.upb.optifacotry.repository.dto.request;

import java.time.Instant;

public record VentanaPreventivaRequestDto(
    Instant inicioIndisponibilidad,
    Instant finIndisponibilidad
) {
}
