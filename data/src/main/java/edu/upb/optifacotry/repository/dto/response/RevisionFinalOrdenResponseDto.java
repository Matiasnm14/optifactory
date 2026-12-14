package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;

public record RevisionFinalOrdenResponseDto(
        String estadoOrden,
        EventoOrdenResponseDto finalizacion,
        AvanceOrdenResponseDto avance,
        String unidad,
        BigDecimal diferenciaAceptadas,
        Estado estado,
        EventoOrdenResponseDto justificacionVigente
) {
    public enum Estado {
        PENDIENTE_RESULTADO,
        OBJETIVO_NO_DISPONIBLE,
        SIN_DIFERENCIA,
        REQUIERE_JUSTIFICACION,
        JUSTIFICADA
    }
}
