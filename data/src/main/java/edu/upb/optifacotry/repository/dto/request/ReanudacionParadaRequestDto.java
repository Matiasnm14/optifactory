package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record ReanudacionParadaRequestDto(@NotNull Instant fin) {}
