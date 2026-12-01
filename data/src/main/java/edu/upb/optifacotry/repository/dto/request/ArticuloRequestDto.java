package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;

public record ArticuloRequestDto(
    @NotBlank String codigo,
    @NotBlank String nombre,
    @NotBlank String categoria,
    @NotBlank String unidad,
    Boolean requiereLote,
    Boolean activo
) {
}
