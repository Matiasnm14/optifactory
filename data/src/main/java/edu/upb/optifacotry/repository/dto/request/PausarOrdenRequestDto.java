package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;

public record PausarOrdenRequestDto(@NotBlank String motivo) {
}
