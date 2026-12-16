package edu.upb.optifacotry.repository.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.UUID;

public record DetalleRecepcionResponseDto(
    UUID id,
    UUID recepcionId,
    UUID articuloId,
    UUID loteId,
    BigDecimal cantidad,
    BigDecimal cantidadEsperada,
    String referenciaLineaCompra,
    String condicion,
    String observaciones,
    BigDecimal cantidadRecibidaAcumulada,
    BigDecimal cantidadPendiente
) {
    @JsonProperty("cantidadExacta")
    public String cantidadExacta() { return cantidad == null ? null : cantidad.toPlainString(); }
}
