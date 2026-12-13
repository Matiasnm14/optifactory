package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

public record DisponibilidadMaterialProduccionResponseDto(
        UUID articuloId, UUID almacenId, UUID loteId, String unidad, BigDecimal disponibles,
        BigDecimal minimoGarantizado, ExistenciaInventarioResponseDto.Estado estado
) {
}
