package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record EvaluacionRetornoResponseDto(UUID id, UUID maquinaId, UUID intervencionId,
        Boolean sinCondicionesPendientes, String condicionesPendientes, UUID registradoPor, Instant registradoEn,
        List<Verificacion> verificaciones, String decision, String motivo, Boolean restriccionesRevisadas,
        UUID responsableId, Instant decididoEn) {
    public record Verificacion(UUID id, String descripcion, String resultado, String justificacion,
            UUID registradoPor, Instant registradoEn) {}
}
