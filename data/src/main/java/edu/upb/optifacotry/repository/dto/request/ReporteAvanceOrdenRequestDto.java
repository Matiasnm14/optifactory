package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record ReporteAvanceOrdenRequestDto(
        @NotNull @PositiveOrZero Long revisionAnterior,
        @NotNull UUID claveOperacion,
        @NotNull UUID turnoId,
        BigDecimal procesadas,
        BigDecimal aceptadas,
        BigDecimal rechazadas,
        BigDecimal pendientes,
        @NotNull Boolean resultadoFinal,
        @NotBlank @Size(max = 2000) String descripcion,
        UUID ultimaCorreccionIdEsperada
) {
}
