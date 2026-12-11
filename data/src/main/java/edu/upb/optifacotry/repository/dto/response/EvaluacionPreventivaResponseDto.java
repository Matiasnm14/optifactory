package edu.upb.optifacotry.repository.dto.response;

import java.util.List;

public record EvaluacionPreventivaResponseDto(
    int generadas,
    int existentes,
    List<RevisionPreventivaResponseDto> revisiones,
    List<PlanPreventivoNoVerificableDto> noVerificables
) {
}
