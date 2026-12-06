package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record RecursoCompatibleRequestDto(
    @NotNull UUID operacionId,
    UUID lineaId,
    UUID maquinaId,
    BigDecimal capacidadCantidad,
    String capacidadUnidad,
    Integer capacidadPeriodoSegundos
) {
}
