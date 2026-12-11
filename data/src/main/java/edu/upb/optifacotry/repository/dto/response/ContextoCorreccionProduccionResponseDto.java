package edu.upb.optifacotry.repository.dto.response;

import edu.upb.optifacotry.repository.entity.TipoOrigenCorreccionProduccion;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

public record ContextoCorreccionProduccionResponseDto(
    TipoOrigenCorreccionProduccion tipoOrigen,
    UUID origenId,
    UUID ordenId,
    String estado,
    String unidad,
    JsonNode cantidades,
    UUID ultimaCorreccionId
) {
}
