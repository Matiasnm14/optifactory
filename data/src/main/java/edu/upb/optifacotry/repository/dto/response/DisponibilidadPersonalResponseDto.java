package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record DisponibilidadPersonalResponseDto(
    PersonaResponseDto persona,
    Instant desde,
    Instant hasta,
    String zonaHoraria,
    List<Periodo> periodos,
    List<AsignacionPersonalResponseDto> asignaciones,
    List<Capacitacion> capacitaciones
) {

    public record Periodo(
        UUID id,
        String tipo,
        Instant inicio,
        Instant fin,
        String motivo,
        TurnoResponseDto turno
    ) {
    }

    public record Capacitacion(
        UUID id,
        UUID capacitacionId,
        String codigo,
        String nombre,
        LocalDate obtenidaEn,
        LocalDate venceEn,
        EstadoCapacitacion estado
    ) {
    }

    public enum EstadoCapacitacion {
        VIGENTE,
        VENCIDA,
        VENCE_DURANTE_INTERVALO,
        NO_VIGENTE_AL_INICIO,
        SIN_DATOS,
        INACTIVA
    }
}
