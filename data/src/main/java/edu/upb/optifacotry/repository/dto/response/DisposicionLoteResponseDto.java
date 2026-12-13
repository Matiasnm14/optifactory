package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record DisposicionLoteResponseDto(
        UUID id, UUID bloqueoId, BigDecimal cantidad, String cantidadNoFinita, String decision, String justificacion,
        UUID responsableId, Instant decididaEn, UUID claveOperacion, UUID reprocesoOrigenId,
        UUID operacionOrdenId, UUID movimientoId, UUID confirmadoPor, Instant confirmadaEn,
        BigDecimal disponibleReproceso, Estado estado, Ajuste ajuste
) {
    public enum Estado {
        APLICADA, AUTORIZADA, PENDIENTE_EJECUCION, EJECUTADA, HISTORICA, PENDIENTE_CONCILIACION,
        ANULADA, CONCILIADA_SIN_SALIDA, CONCILIADA_CON_SALIDA, NO_VERIFICADA
    }

    public enum TipoAjuste { ANULACION, CONCILIACION_SIN_SALIDA, CONCILIACION_CON_SALIDA }

    public record Ajuste(TipoAjuste tipo, String justificacion, UUID responsableId, Instant registradaEn,
                         UUID claveOperacion) {
    }
}
