package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PausarOrdenRequestDto(@NotBlank @Size(max = 2000) String motivo) {
}
