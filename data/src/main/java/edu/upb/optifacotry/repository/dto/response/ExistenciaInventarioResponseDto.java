package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

public record ExistenciaInventarioResponseDto(
        UUID articuloId, String articuloCodigo, String articuloNombre, String unidad,
        UUID almacenId, String almacenNombre, UUID loteId, String loteCodigo, Alcance alcance,
        BigDecimal existentes, BigDecimal reservadas, BigDecimal bloqueadas,
        BigDecimal disponibles, BigDecimal deficit, Estado estado) {

    public enum Alcance { LOTE, SIN_LOTE, RESERVA_SIN_LOTE_ASIGNADO }
    public enum Estado { VERIFICADO, NO_VERIFICADO }
}
