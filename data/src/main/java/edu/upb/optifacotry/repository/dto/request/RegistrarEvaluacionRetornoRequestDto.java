package edu.upb.optifacotry.repository.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record RegistrarEvaluacionRetornoRequestDto(@NotNull UUID maquinaId, @NotNull UUID intervencionId,
        @NotNull Boolean sinCondicionesPendientes, @Size(max = 4000) String condicionesPendientes,
        @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid Verificacion> verificaciones) {
    @JsonAnySetter
    public void rechazarCampoDesconocido(String campo, Object valor) {
        throw new IllegalArgumentException("Campo no permitido: " + campo);
    }

    public record Verificacion(@NotBlank @Size(max = 2000) String descripcion,
            @NotBlank String resultado, @Size(max = 2000) String justificacion) {
        @JsonAnySetter
        public void rechazarCampoDesconocido(String campo, Object valor) {
            throw new IllegalArgumentException("Campo no permitido: " + campo);
        }
    }
}
