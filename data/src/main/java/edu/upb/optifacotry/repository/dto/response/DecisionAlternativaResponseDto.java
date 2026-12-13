package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.UUID;

public record DecisionAlternativaResponseDto(
        UUID evaluacionId, UUID ordenId, UUID alternativaId, String justificacion,
        UUID aprobadoPor, String nombreResponsable, Instant aprobadoEn) {
}
