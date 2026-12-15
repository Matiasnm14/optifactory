package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;

public record ConfirmarAplicacionAlternativaDto(
        @NotNull @Pattern(regexp = "[a-f0-9]{64}") String confirmacion, Instant inicioSolicitado) {
}
