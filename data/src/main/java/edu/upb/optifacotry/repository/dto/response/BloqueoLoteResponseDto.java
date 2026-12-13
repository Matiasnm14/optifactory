package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record BloqueoLoteResponseDto(
        UUID id, UUID loteId, UUID almacenId, BigDecimal cantidad, String cantidadNoFinita, String usosRestringidos, String motivo,
        UUID responsableId, Instant bloqueadoEn, UUID articuloId, String unidad, UUID claveOperacion, UUID reservaId,
        BigDecimal pendienteDecision, BigDecimal asignadaReproceso, BigDecimal pendienteEjecucion,
        BigDecimal pendienteConciliacion,
        BigDecimal cantidadRestringida, BigDecimal restringidaReserva, BigDecimal restringidaProduccion,
        BigDecimal restringidaMantenimiento, BigDecimal restringidaSalidaGeneral, Estado estado
) {
    public enum Estado { PENDIENTE, PARCIAL, CERRADO, NO_VERIFICADO }
}
