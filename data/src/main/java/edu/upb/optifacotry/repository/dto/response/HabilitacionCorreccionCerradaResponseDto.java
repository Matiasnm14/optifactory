package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.UUID;

public record HabilitacionCorreccionCerradaResponseDto(
    UUID id,
    UUID usuarioId,
    UUID areaId,
    UUID otorgadaPor,
    Instant otorgadaEn,
    UUID retiradaPor,
    Instant retiradaEn
) {
}
