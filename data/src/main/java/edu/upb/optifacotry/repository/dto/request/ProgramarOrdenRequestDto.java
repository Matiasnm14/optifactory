package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public record ProgramarOrdenRequestDto(
        @NotNull UUID lineaId,
        @NotNull UUID turnoId,
        @NotNull Instant inicioProgramado,
        @NotNull Instant finProgramado,
        Instant programadoEnEsperado,
        @Size(max = 2000) String motivo
) {
}
