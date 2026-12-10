package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.UUID;

public record CambioEstadoIntervencionResponseDto(UUID intervencionId, String estadoAnterior, String estadoNuevo,
        String verificacion, String resultado, UUID responsableId, Instant cambiadoEn) {}
