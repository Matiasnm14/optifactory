package edu.upb.optifacotry.repository.dto.request;

import edu.upb.optifacotry.repository.entity.UsoInventario;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

public record BloqueoLoteRequestDto(
        @NotNull UUID loteId, @NotNull UUID almacenId, @NotNull @Positive BigDecimal cantidad,
        @NotEmpty Set<@NotNull UsoInventario> usosRestringidos, @NotBlank String motivo,
        @NotNull UUID claveOperacion, UUID reservaId
) {
}
