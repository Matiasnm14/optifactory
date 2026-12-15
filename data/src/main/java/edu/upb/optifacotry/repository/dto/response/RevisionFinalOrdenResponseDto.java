package edu.upb.optifacotry.repository.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

public record RevisionFinalOrdenResponseDto(
        String estadoOrden,
        EventoOrdenResponseDto finalizacion,
        AvanceOrdenResponseDto avance,
        String unidad,
        BigDecimal diferenciaAceptadas,
        Estado estado,
        EventoOrdenResponseDto justificacionVigente,
        ControlCierre controlCierre,
        long revisionEjecucion,
        long revisionProgramacion
) {
    @JsonProperty("diferenciaAceptadasExacta")
    public String diferenciaAceptadasExacta() {
        return diferenciaAceptadas == null ? null : diferenciaAceptadas.toPlainString();
    }

    public record ControlCierre(long reservasPendientesVisibles, List<BloqueoCierre> bloqueos) {}

    public enum BloqueoCierre {
        ESTADO_NO_FINALIZADO,
        RESULTADO_NO_CONFIRMADO,
        UNIDADES_PENDIENTES,
        OBJETIVO_NO_DISPONIBLE,
        JUSTIFICACION_REQUERIDA,
        RESERVAS_PENDIENTES,
        RESERVAS_FUERA_DE_ALCANCE
    }

    public enum Estado {
        PENDIENTE_RESULTADO,
        OBJETIVO_NO_DISPONIBLE,
        SIN_DIFERENCIA,
        REQUIERE_JUSTIFICACION,
        JUSTIFICADA
    }
}
