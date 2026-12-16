package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record CerrarOrdenRequestDto(@NotNull @Positive Long revisionEsperada,
                                    UUID ultimaCorreccionIdEsperada, UUID justificacionIdEsperada) {}
