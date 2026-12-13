package edu.upb.optifacotry.repository.dto.response;

import edu.upb.optifacotry.repository.entity.UsoInventario;

import java.math.BigDecimal;
import java.util.UUID;

public record ExistenciaInventarioResponseDto(
        UUID articuloId, String articuloCodigo, String articuloNombre, String unidad,
        UUID almacenId, String almacenNombre, UUID loteId, String loteCodigo, Alcance alcance,
        boolean articuloActivo, boolean almacenActivo,
        BigDecimal existentes, BigDecimal reservadas, BigDecimal bloqueadas, BigDecimal bloqueoGlobalAplicable,
        BigDecimal disponibles, BigDecimal deficit, BigDecimal minimoGarantizado, Estado estado,
        UsoInventario uso, BigDecimal reservadasBloqueadas) {

    public enum Alcance { LOTE, SIN_LOTE, RESERVA_SIN_LOTE_ASIGNADO, STOCK_HISTORICO_SIN_LOTE }
    public enum Estado { VERIFICADO, NO_VERIFICADO }
}
