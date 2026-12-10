package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.UUID;

public record PrevisionReparacionResponseDto(UUID intervencionId, UUID maquinaId, String maquinaCodigo,
        String maquinaNombre, String estadoIntervencion, String situacion, Instant finalizacionPrevista) {}
