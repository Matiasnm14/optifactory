package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record RegistroProduccionRequestDto(
    @NotNull UUID operacionOrdenId,
    UUID lineaId,
    @NotNull UUID turnoId,
    BigDecimal total,
    BigDecimal aceptadas,
    BigDecimal rechazadas,
    BigDecimal pendientes,
    @NotNull UUID claveOperacion
) {
}
