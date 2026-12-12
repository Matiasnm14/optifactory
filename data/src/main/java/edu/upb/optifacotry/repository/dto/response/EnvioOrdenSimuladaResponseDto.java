package edu.upb.optifacotry.repository.dto.response;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record EnvioOrdenSimuladaResponseDto(
        UUID id,
        UUID ordenId,
        UUID fuenteId,
        UUID maquinaId,
        String correlacion,
        JsonNode contenido,
        Estado estado,
        Instant creadoEn,
        Instant enviadoEn,
        Instant venceEn,
        JsonNode respuesta,
        String motivo,
        Instant respondidoEn) {

    public enum Estado {
        PENDIENTE_DE_ENVIO, ENVIADA, RECIBIDA, RECHAZADA, SIN_CONFIRMACION
    }
}
