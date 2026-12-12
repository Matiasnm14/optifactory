package edu.upb.optifacotry.repository.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import edu.upb.optifacotry.repository.entity.TipoOrigenCorreccionProduccion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record CorreccionProduccionRequestDto(
    @NotNull TipoOrigenCorreccionProduccion tipoOrigen,
    @NotNull UUID origenId,
    @JsonProperty(value = "ultimaCorreccionIdEsperada", required = true) UUID ultimaCorreccionIdEsperada,
    @NotNull UUID claveOperacion,
    @NotNull @Valid Cantidades cantidades,
    @NotBlank @Size(max = 2000) String motivo
) {
    @JsonAnySetter
    public void rechazarCampoDesconocido(String campo, Object valor) {
        throw new IllegalArgumentException("Campo no permitido: " + campo);
    }

    public record Cantidades(
        @NotNull BigDecimal procesadas,
        @NotNull BigDecimal aceptadas,
        @NotNull BigDecimal rechazadas,
        @NotNull BigDecimal pendientes
    ) {
        @JsonAnySetter
        public void rechazarCampoDesconocido(String campo, Object valor) {
            throw new IllegalArgumentException("Campo no permitido: " + campo);
        }
    }
}
