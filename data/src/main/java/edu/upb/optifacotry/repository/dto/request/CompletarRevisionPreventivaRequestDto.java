package edu.upb.optifacotry.repository.dto.request;

import java.util.UUID;

public record CompletarRevisionPreventivaRequestDto(
    String resultado,
    UUID intervencionId
) {
}
