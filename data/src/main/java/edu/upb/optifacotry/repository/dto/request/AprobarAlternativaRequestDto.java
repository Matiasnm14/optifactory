package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record AprobarAlternativaRequestDto(
        @NotNull UUID alternativaId,
        @NotBlank @Size(max = 2000) String justificacion) {
}
