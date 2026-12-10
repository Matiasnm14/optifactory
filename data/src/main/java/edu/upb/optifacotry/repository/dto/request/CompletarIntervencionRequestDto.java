package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;

public record CompletarIntervencionRequestDto(@NotBlank String verificacion, @NotBlank String resultado) {}
