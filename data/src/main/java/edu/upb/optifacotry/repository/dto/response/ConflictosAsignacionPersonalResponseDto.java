package edu.upb.optifacotry.repository.dto.response;

import java.util.List;
import java.util.UUID;

public record ConflictosAsignacionPersonalResponseDto(
    boolean puedeGuardar,
    List<Hallazgo> bloqueos,
    List<Hallazgo> advertencias
) {
    public record Hallazgo(Codigo codigo, String detalle, UUID capacitacionId, Integer requeridos,
                            Integer cubiertos) {
    }

    public enum Codigo {
        PERSONA_INACTIVA,
        LINEA_INACTIVA,
        ASIGNACION_SOLAPADA,
        AUSENCIA,
        HORARIO_INCOMPATIBLE,
        CAPACITACION_FALTANTE,
        CAPACITACION_VENCIDA,
        COBERTURA_CAPACITACION_INSUFICIENTE,
        DOTACION_INSUFICIENTE
    }
}
