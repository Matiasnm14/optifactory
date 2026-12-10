package edu.upb.optifacotry.repository.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

public record EstimacionReparacionRequestDto(@NotNull UUID intervencionId,
        @NotNull Instant finalizacionEstimada, String motivo) {
    @JsonAnySetter
    public void rechazarCampoDesconocido(String campo, Object valor) {
        throw new IllegalArgumentException("Campo no permitido: " + campo);
    }
}
