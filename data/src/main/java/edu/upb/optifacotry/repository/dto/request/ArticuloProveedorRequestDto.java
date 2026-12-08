package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ArticuloProveedorRequestDto(
    @NotNull UUID articuloId,
    @NotNull UUID proveedorId,
    String referencia
) {
}
