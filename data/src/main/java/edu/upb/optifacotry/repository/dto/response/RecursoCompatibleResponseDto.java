package edu.upb.optifacotry.repository.dto.response;

import java.util.UUID;
import java.math.BigDecimal;

public record RecursoCompatibleResponseDto(
    UUID id,
    UUID operacionId,
    UUID lineaId,
    UUID maquinaId,
    BigDecimal capacidadCantidad,
    String capacidadUnidad,
    Integer capacidadPeriodoSegundos
) {
}
