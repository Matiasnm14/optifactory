package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public record AsignacionPersonalRequestDto(
    @NotNull UUID personaId,
    UUID lineaId,
    UUID operacionOrdenId,
    @NotNull Instant inicio,
    @NotNull Instant fin
) {
}
