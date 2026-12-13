package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record DisposicionLoteResponseDto(
        UUID id, UUID bloqueoId, BigDecimal cantidad, String decision, String justificacion,
        UUID responsableId, Instant decididaEn, UUID claveOperacion, UUID reprocesoOrigenId,
        UUID operacionOrdenId, UUID movimientoId, UUID confirmadoPor, Instant confirmadaEn,
        BigDecimal disponibleReproceso, Estado estado
) {
    public enum Estado { APLICADA, AUTORIZADA, PENDIENTE_EJECUCION, EJECUTADA, HISTORICA }
}
