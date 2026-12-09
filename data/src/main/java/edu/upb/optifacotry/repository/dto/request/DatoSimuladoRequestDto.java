package edu.upb.optifacotry.repository.dto.request;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;
import java.util.List;

/** Contrato de una observación emitida por una fuente simulada. */
public record DatoSimuladoRequestDto(
        UUID fuenteId,
        UUID maquinaId,
        String identificadorExterno,
        String variable,
        JsonNode valor,
        String unidad,
        String estado,
        Instant origenEn,
        List<MedicionSimuladaDto> mediciones
) {
}
