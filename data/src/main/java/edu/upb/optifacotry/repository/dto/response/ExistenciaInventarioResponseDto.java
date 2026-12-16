package edu.upb.optifacotry.repository.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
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

    @JsonProperty("existentesExactos")
    public String existentesExactos() { return exacto(existentes); }
    @JsonProperty("reservadasExactas")
    public String reservadasExactas() { return exacto(reservadas); }
    @JsonProperty("bloqueadasExactas")
    public String bloqueadasExactas() { return exacto(bloqueadas); }
    @JsonProperty("bloqueoGlobalAplicableExacto")
    public String bloqueoGlobalAplicableExacto() { return exacto(bloqueoGlobalAplicable); }
    @JsonProperty("disponiblesExactos")
    public String disponiblesExactos() { return exacto(disponibles); }
    @JsonProperty("deficitExacto")
    public String deficitExacto() { return exacto(deficit); }
    @JsonProperty("minimoGarantizadoExacto")
    public String minimoGarantizadoExacto() { return exacto(minimoGarantizado); }
    @JsonProperty("reservadasBloqueadasExactas")
    public String reservadasBloqueadasExactas() { return exacto(reservadasBloqueadas); }

    private static String exacto(BigDecimal valor) { return valor == null ? null : valor.toPlainString(); }

    public enum Alcance { LOTE, SIN_LOTE, RESERVA_SIN_LOTE_ASIGNADO, STOCK_HISTORICO_SIN_LOTE }
    public enum Estado { VERIFICADO, NO_VERIFICADO }
}
