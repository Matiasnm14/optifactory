package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DisponibilidadProgramacionResponseDto(
        UUID lineaId, Instant inicioProgramado, Instant finProgramado, Materiales materiales, Personal personal
) {
    public enum Estado {
        CUBIERTO, FALTANTE, NO_VERIFICADO
    }

    public record Materiales(Estado estado, BigDecimal cantidadObjetivo,
                             List<UUID> operacionesSinRecetaVerificada, List<MaterialProgramacion> requeridos) {
    }

    public record Material(UUID articuloId, String nombre, String unidad, BigDecimal cantidadRequerida) {
    }

    public record MaterialProgramacion(UUID articuloId, String nombre, String unidad, BigDecimal cantidadRequerida,
                                       BigDecimal coberturaReservada, BigDecimal saldoUtilizable, BigDecimal faltanteConfirmado) {
    }

    public record Personal(Estado estado, Integer dotacionMinima, List<TramoCobertura> dotacion,
                           List<CoberturaCapacitacion> capacitaciones) {
    }

    public record TramoCobertura(Instant inicio, Instant fin, int disponiblesVerificados, Integer faltantesConfirmados,
                                 Estado estado) {
    }

    public record CoberturaCapacitacion(UUID capacitacionId, Integer cantidadRequerida,
                                       Estado estado, List<TramoCobertura> tramos, String capacitacionNombre) {
    }
}
