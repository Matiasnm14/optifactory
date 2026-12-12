package edu.upb.optifacotry.repository.dto.response;

import java.util.UUID;

public record PlanPreventivoNoVerificableDto(
    UUID planId,
    UUID maquinaId,
    String maquinaCodigo,
    String maquinaNombre,
    String contador,
    String motivo
) {
}
