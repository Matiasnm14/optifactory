package edu.upb.optifacotry.repository.dto.request;

import tools.jackson.databind.JsonNode;

public record MedicionSimuladaDto(String variable, JsonNode valor, String unidad) {
}
