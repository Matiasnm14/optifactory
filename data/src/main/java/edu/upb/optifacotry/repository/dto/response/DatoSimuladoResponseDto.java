package edu.upb.optifacotry.repository.dto.response;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record DatoSimuladoResponseDto(
        UUID mensajeId, UUID fuenteId, UUID maquinaId, String identificadorExterno,
        String variable, JsonNode valor, String unidad, String estado,
        Instant origenEn, Instant recibidoEn, boolean valido, String error
) {
}
