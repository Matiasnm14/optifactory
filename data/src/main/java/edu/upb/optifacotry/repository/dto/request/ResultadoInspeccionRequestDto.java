package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

public record ResultadoInspeccionRequestDto(
    @NotNull UUID inspeccionId,
    @NotNull UUID muestraId,
    @NotNull UUID controlId,
    @NotNull JsonNode valor,
    String unidad
) {
}
