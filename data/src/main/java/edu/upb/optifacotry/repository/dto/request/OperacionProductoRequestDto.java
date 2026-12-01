package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record OperacionProductoRequestDto(
    @NotNull UUID versionId,
    @NotBlank String nombre,
    @NotNull @Positive Integer secuencia
) {
}
