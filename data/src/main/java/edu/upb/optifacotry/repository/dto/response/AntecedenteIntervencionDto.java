package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.UUID;

public record AntecedenteIntervencionDto(UUID id, UUID solicitudId, String estado, String diagnostico,
        String actividades, String resultado, String verificacion, Instant inicioIndisponibilidad,
        Instant finIndisponibilidad) {}
