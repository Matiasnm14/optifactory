package edu.upb.optifacotry.repository.dto.response;

import edu.upb.optifacotry.repository.dto.request.CompararAlternativasRequestDto.Tipo;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ComparacionInterrupcionResponseDto(
        UUID id, UUID autorId, Contexto contexto, List<Opcion> alternativas, DecisionAlternativaResponseDto decision) {

    public record Contexto(
            UUID ordenId, String ordenCodigo, UUID paradaId, Instant inicioParada, Instant finParada,
            String descripcionParada, UUID lineaAfectadaId, String lineaAfectada,
            UUID maquinaAfectadaId, String maquinaAfectada, String unidad, BigDecimal cantidadPendiente,
            long revisionAvance, String estadoAvance, Instant fechaLimite, Instant evaluadaEn) {
    }

    public record Opcion(
            UUID id, String nombre, Tipo tipo, UUID lineaId, String linea, Instant disponibleDesde,
            Instant inicioEstimado, String supuestos, BigDecimal cantidadPendiente, Instant evaluadaEn,
            Instant finalizacionEstimada, Long retrasoSegundos, JsonNode recursosRequeridos,
            JsonNode restricciones, JsonNode datosNoVerificables) {
    }
}
