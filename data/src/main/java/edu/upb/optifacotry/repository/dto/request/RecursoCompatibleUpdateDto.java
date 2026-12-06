package edu.upb.optifacotry.repository.dto.request;

import java.math.BigDecimal;
import java.util.UUID;

public record RecursoCompatibleUpdateDto(
    UUID operacionId,
    UUID lineaId,
    UUID maquinaId,
    BigDecimal capacidadCantidad,
    String capacidadUnidad,
    Integer capacidadPeriodoSegundos
) {
}
