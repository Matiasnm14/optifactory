package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

public record JustificarResultadoOrdenRequestDto(
        @NotNull @Positive Long revisionEsperada,
        UUID ultimaCorreccionIdEsperada,
        UUID justificacionAnteriorId,
        JsonNode motivo
) {
}
