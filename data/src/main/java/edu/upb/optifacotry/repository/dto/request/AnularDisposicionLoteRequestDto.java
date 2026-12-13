package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record AnularDisposicionLoteRequestDto(@NotBlank String justificacion, @NotNull UUID claveOperacion) {
}
