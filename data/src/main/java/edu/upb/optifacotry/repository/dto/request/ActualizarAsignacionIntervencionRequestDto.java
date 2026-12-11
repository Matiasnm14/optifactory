package edu.upb.optifacotry.repository.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

public record ActualizarAsignacionIntervencionRequestDto(@NotNull UUID tecnicoId, @NotBlank String prioridad,
        @NotNull Instant fechaObjetivo) {
    @JsonAnySetter
    public void rechazarCampoDesconocido(String campo, Object valor) {
        throw new IllegalArgumentException("Campo de asignación no permitido: " + campo);
    }
}
