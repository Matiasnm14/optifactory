package edu.upb.optifacotry.repository.dto.response;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ResultadoAplicacionAlternativaDto(
        UUID id, UUID evaluacionId, UUID alternativaId, UUID responsableId, Instant registradaEn,
        String estado, JsonNode restricciones, JsonNode datosNoVerificables, List<Cambio> cambios) {

    public record Cambio(String entidad, UUID registroId, JsonNode propuesto, JsonNode realizado, String estado,
                         String motivo) {
    }
}
