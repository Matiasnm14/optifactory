package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record EnviarOrdenSimuladaRequestDto(@NotNull Escenario escenario, @Size(max = 500) String motivo) {
    public enum Escenario {
        RECEPCION, RECHAZO, SIN_RESPUESTA
    }
}
