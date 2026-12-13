package edu.upb.optifacotry.repository.dto.request;

import edu.upb.optifacotry.repository.entity.DecisionLote;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

public record DisposicionLoteRequestDto(
        @NotNull UUID bloqueoId, @NotNull @Positive BigDecimal cantidad, @NotNull DecisionLote decision,
        @NotBlank String justificacion, @NotNull UUID claveOperacion, UUID reprocesoOrigenId, UUID operacionOrdenId
) {
}
