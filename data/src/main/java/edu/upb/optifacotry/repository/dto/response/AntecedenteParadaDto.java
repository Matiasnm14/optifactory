package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.UUID;

public record AntecedenteParadaDto(UUID id, Instant inicio, Instant fin, String descripcion,
                                    UUID causaId, String causa) {}
