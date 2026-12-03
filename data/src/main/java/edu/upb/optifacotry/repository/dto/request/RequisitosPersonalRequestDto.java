package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.List;
import java.util.UUID;

public record RequisitosPersonalRequestDto(
        @NotNull @PositiveOrZero Integer dotacionMinima,
        @NotNull List<@NotNull @Valid CapacitacionRequerida> capacitaciones
) {
    public record CapacitacionRequerida(
            @NotNull UUID capacitacionId,
            @NotNull @Positive Integer cantidadPersonas
    ) {
    }
}
