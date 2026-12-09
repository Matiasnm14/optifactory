package edu.upb.optifacotry.repository.dto.request;

import edu.upb.optifacotry.repository.entity.EstadoLinea;
import jakarta.validation.constraints.NotNull;

public record EstadoManualLineaRequestDto(@NotNull EstadoLinea estado) { }
