package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record CapacitacionRequeridaLineaRequestDto(
    @NotNull UUID lineaId,
    @NotNull UUID capacitacionId,
    @NotNull @Positive Integer cantidadPersonas
) {
}
