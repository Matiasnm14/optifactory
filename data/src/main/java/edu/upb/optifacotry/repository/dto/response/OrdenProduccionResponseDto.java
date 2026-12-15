package edu.upb.optifacotry.repository.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record OrdenProduccionResponseDto(
    UUID id,
    String codigo,
    UUID versionId,
    BigDecimal cantidadObjetivo,
    String prioridad,
    LocalDate fechaObjetivo,
    String estado,
    UUID areaId,
    UUID lineaId,
    UUID turnoId,
    Instant inicioProgramado,
    Instant finProgramado,
    UUID programadoPor,
    Instant programadoEn,
    UUID creadoPor,
    Instant creadoEn,
    String productoNombre,
    String lineaNombre
) {
    @JsonProperty("cantidadObjetivoExacta")
    public String cantidadObjetivoExacta() {
        return cantidadObjetivo == null ? null : cantidadObjetivo.toPlainString();
    }
}
