package edu.upb.optifacotry.repository.dto.response;

import java.util.List;
import java.util.UUID;

public record MuestraInspeccionResponseDto(UUID id, UUID inspeccionId, int numero,
                                         List<ResultadoInspeccionResponseDto> resultados) {
}
