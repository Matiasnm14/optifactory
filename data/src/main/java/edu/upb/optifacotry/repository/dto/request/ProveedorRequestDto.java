package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;

public record ProveedorRequestDto(
    @NotBlank String codigo,
    @NotBlank String nombre,
    String contacto,
    Boolean activo
) {
}
