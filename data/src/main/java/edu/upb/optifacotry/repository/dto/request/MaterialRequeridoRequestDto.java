package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

public record MaterialRequeridoRequestDto(
    @NotNull UUID operacionId,
    @NotNull UUID articuloId,
    @NotNull @Positive BigDecimal cantidadPorUnidad
) {
}
