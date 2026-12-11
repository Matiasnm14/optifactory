package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record PrepararOrdenSimuladaRequestDto(@NotNull UUID ordenId, @NotNull UUID maquinaId) {
}
