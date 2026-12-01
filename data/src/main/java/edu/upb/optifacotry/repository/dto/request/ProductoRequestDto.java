package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ProductoRequestDto(
    @NotBlank String codigo,
    @NotBlank String nombre,
    @NotBlank String unidad,
    UUID articuloId,
    @NotNull Boolean activo
) {
}
