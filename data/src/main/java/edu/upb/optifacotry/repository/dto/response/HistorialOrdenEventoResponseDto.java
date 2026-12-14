package edu.upb.optifacotry.repository.dto.response;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record HistorialOrdenEventoResponseDto(UUID id, String fuente, String tipo, Instant ocurridoEn,
                                             String responsableNombre, String estadoAnterior, String estadoNuevo,
                                             String motivo, JsonNode detalle) {
}
