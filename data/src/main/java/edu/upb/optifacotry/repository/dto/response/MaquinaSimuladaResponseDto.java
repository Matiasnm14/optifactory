package edu.upb.optifacotry.repository.dto.response;

import java.util.UUID;

public record MaquinaSimuladaResponseDto(
        UUID id, String codigo, String nombre, UUID fuenteId, String identificadorExterno) {
}
