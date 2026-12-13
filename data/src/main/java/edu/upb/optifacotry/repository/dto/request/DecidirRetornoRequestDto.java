package edu.upb.optifacotry.repository.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record DecidirRetornoRequestDto(@NotBlank String decision, @Size(max = 4000) String motivo,
        @NotNull Boolean restriccionesRevisadas) {
    @JsonAnySetter
    public void rechazarCampoDesconocido(String campo, Object valor) {
        throw new IllegalArgumentException("Campo no permitido: " + campo);
    }
}
