package edu.upb.optifacotry.repository.dto.request;

import tools.jackson.databind.JsonNode;

public record PausarOrdenRequestDto(JsonNode motivo) {
}
