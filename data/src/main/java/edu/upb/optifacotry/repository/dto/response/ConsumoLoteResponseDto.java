package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

public record ConsumoLoteResponseDto(
        UUID movimientoId, UUID loteId, String codigoLote, UUID articuloId, String articulo, String unidad,
        UUID ordenId, String codigoOrden, UUID operacionOrdenId, String operacion, BigDecimal cantidadNeta) {
}
