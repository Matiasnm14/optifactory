package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ConciliarDisposicionLoteRequestDto(
        @NotBlank String justificacion, @NotNull UUID claveOperacion, UUID movimientoId
) {
}
