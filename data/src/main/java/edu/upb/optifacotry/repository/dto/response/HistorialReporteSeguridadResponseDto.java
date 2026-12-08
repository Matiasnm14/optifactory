package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record HistorialReporteSeguridadResponseDto(UUID reporteId, String estadoActual, List<Evento> eventos) {

    public record Evento(Tipo tipo, UUID registroId, Instant ocurridoEn, UUID actorId, String estadoReporte,
                         Accion accion, Alcance suspension) {
    }

    public enum Tipo {
        REPORTE_REGISTRADO, ACCION_ASIGNADA, ACTIVIDAD_SUSPENDIDA, REANUDACION_AUTORIZADA
    }

    public record Accion(String descripcion, UUID responsableId, LocalDate fechaObjetivo, String estado) {
    }

    public record Alcance(UUID areaId, UUID lineaId, UUID operacionOrdenId, String motivo) {
    }
}
