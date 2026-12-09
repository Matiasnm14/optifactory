package edu.upb.optifacotry.repository.dto.response;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

public record ResultadoInspeccionResponseDto(
    UUID id,
    UUID inspeccionId,
    UUID muestraId,
    UUID controlId,
    JsonNode valor,
    String unidad,
    JsonNode criterioAplicado,
    String resultado
) {
}
