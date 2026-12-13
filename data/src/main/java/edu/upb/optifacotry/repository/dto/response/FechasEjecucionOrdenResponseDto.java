package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;

public record FechasEjecucionOrdenResponseDto(
        Instant inicioReal,
        Pausa ultimaPausa,
        Instant ultimaReanudacionEn,
        long revisionEjecucion,
        String estado
) {
    public record Pausa(Instant ocurridaEn, String motivo) {
    }
}
