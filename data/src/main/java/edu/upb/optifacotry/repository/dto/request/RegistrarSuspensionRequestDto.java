package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;

import java.util.UUID;

public record RegistrarSuspensionRequestDto(
    UUID areaId,
    UUID lineaId,
    UUID operacionOrdenId,
    @NotBlank String motivo
) {
}
