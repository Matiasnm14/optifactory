package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record SolicitudReposicionRequestDto(
    @NotNull UUID articuloId,
    @NotNull @Positive BigDecimal cantidad,
    @NotBlank String motivo,
    UUID ordenId,
    UUID areaId,
    UUID solicitanteId,
    Instant creadaEn,
    String estado,
    String decision,
    String justificacion,
    UUID decididoPor,
    Instant decididoEn
) {
}
