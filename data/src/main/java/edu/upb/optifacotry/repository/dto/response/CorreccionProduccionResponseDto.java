package edu.upb.optifacotry.repository.dto.response;

import edu.upb.optifacotry.repository.entity.TipoOrigenCorreccionProduccion;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record CorreccionProduccionResponseDto(
    UUID id,
    UUID registroId,
    JsonNode valoresAnteriores,
    JsonNode valoresNuevos,
    String motivo,
    UUID responsableId,
    Instant corregidoEn,
    TipoOrigenCorreccionProduccion tipoOrigen,
    UUID origenId,
    UUID reporteId,
    Long revision,
    UUID correccionAnteriorId,
    UUID habilitacionId
) {
}
