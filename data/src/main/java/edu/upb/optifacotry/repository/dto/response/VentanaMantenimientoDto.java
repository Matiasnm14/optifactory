package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.UUID;

public record VentanaMantenimientoDto(
    UUID revisionId,
    UUID planId,
    UUID maquinaId,
    String maquinaCodigo,
    String maquinaNombre,
    String actividades,
    String estado,
    Instant inicioIndisponibilidad,
    Instant finIndisponibilidad
) {
}
