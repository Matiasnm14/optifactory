package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.UUID;

public record DecisionRetornoResponseDto(UUID evaluacionId, UUID intervencionId, UUID maquinaId,
        String decision, String motivo, Boolean restriccionesRevisadas, UUID responsableId, Instant decididoEn) {}
