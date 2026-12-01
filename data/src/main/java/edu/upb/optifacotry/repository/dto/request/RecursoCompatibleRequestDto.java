package edu.upb.optifacotry.repository.dto.request;

import java.util.UUID;
import java.math.BigDecimal;

public record RecursoCompatibleRequestDto(
    UUID operacionId,
    UUID lineaId,
    UUID maquinaId,
    BigDecimal capacidadCantidad,
    String capacidadUnidad,
    Integer capacidadPeriodoSegundos
) {
}
