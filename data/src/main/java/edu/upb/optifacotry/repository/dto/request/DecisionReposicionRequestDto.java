package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;

public record DecisionReposicionRequestDto(@NotNull Decision decision, String justificacion) {
    public enum Decision { APROBAR, RECHAZAR }
}
