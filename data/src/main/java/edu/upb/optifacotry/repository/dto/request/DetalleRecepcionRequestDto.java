package edu.upb.optifacotry.repository.dto.request;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.UUID;

public record DetalleRecepcionRequestDto(
    UUID recepcionId,
    UUID articuloId,
    UUID loteId,
    BigDecimal cantidad,
    BigDecimal cantidadEsperada,
    String referenciaLineaCompra,
    String condicion,
    JsonNode observaciones,
    UUID claveOperacion
) {
}
