package edu.upb.optifacotry.repository.dto.response;

import edu.upb.optifacotry.repository.dto.response.ConflictosAsignacionPersonalResponseDto.Hallazgo;

import java.util.List;

public record RegistroAsignacionPersonalResponseDto(
        AsignacionPersonalResponseDto asignacion,
        List<Hallazgo> advertencias
) {
}
