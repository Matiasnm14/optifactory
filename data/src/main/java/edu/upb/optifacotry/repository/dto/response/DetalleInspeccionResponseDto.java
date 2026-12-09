package edu.upb.optifacotry.repository.dto.response;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DetalleInspeccionResponseDto(
        UUID id, UUID ordenId, UUID loteId, UUID inspectorId, Instant realizadaEn, Integer cantidadMuestras,
        String estado, boolean registroPorMuestras, int muestrasRegistradas, List<Control> controles,
        List<MuestraInspeccionResponseDto> muestras, List<ResultadoInspeccionResponseDto> resultadosSinMuestra
) {
    public record Control(UUID controlId, String nombre, String unidad, JsonNode criterio, boolean obligatorio) {
    }
}
