package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ReporteAvanceOrdenResponseDto(
        UUID id,
        long revision,
        UUID operacionOrdenId,
        UUID lineaId,
        UUID turnoId,
        BigDecimal procesadas,
        BigDecimal aceptadas,
        BigDecimal rechazadas,
        BigDecimal pendientes,
        boolean resultadoFinal,
        String descripcion,
        UUID responsableId,
        Instant registradoEn
) {
}
