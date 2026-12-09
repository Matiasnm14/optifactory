package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record MuestraInspeccionRequestDto(@NotNull @Positive Integer numero) {
}
