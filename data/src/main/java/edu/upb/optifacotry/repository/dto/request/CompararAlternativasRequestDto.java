package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CompararAlternativasRequestDto(
        @NotNull UUID ordenId, @NotNull UUID paradaId,
        @NotNull @Size(min = 2, max = 10) List<@NotNull @Valid Opcion> alternativas) {

    public enum Tipo { ESPERAR_REPARACION, TRASLADAR_PRODUCCION }

    public record Opcion(
            @NotBlank @Size(max = 100) String nombre,
            @NotNull Tipo tipo,
            UUID lineaId,
            Instant disponibleDesde,
            @NotBlank @Size(max = 2000) String supuestos) {
    }
}
