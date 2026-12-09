package edu.upb.optifacotry.repository.dto.response;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;
import java.util.List;
import edu.upb.optifacotry.repository.dto.request.MedicionSimuladaDto;

public record DatoSimuladoResponseDto(
        UUID mensajeId, UUID fuenteId, UUID maquinaId, String identificadorExterno,
        String variable, JsonNode valor, String unidad, String estado,
        Instant origenEn, Instant recibidoEn, boolean valido, String error,
        List<MedicionSimuladaDto> mediciones
) {
}
