package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record CrearOrdenProduccionRequestDto(
    @NotNull UUID areaId,
    @NotNull UUID versionId,
    @NotNull @Positive BigDecimal cantidadObjetivo,
    @NotNull LocalDate fechaObjetivo
) {
}
