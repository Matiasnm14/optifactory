package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import tools.jackson.databind.JsonNode;

public record CancelarOrdenRequestDto(@NotBlank String estadoEsperado,
                                      @NotNull @PositiveOrZero Long revisionEjecucionEsperada,
                                      @NotNull @PositiveOrZero Long revisionProgramacionEsperada, JsonNode motivo) {}
