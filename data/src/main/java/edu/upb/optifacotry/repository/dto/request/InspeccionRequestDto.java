package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record InspeccionRequestDto(UUID ordenId, UUID loteId, @NotNull @Positive Integer cantidadMuestras) {
}
