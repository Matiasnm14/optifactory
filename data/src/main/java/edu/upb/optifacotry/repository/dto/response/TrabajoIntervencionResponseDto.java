package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TrabajoIntervencionResponseDto(UUID id, UUID intervencionId, UUID claveOperacion,
        String diagnostico, String actividades, UUID responsableId, Instant registradoEn, List<Repuesto> repuestos) {
    public record Repuesto(UUID articuloId, BigDecimal cantidad, String unidad,
                           UUID almacenId, UUID loteId, UUID movimientoId) {}
}
