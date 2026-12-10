package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record TrabajoIntervencionRequestDto(@NotNull UUID claveOperacion, @NotBlank String diagnostico,
        @NotBlank String actividades, List<@NotNull @Valid Repuesto> repuestos) {
    public record Repuesto(@NotNull UUID articuloId, @NotNull UUID almacenId, UUID loteId,
                           @NotNull @Positive BigDecimal cantidad) {}
}
