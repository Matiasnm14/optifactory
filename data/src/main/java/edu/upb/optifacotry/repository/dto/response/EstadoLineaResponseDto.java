package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record EstadoLineaResponseDto(
        UUID id, UUID areaId, String nombre, Boolean activo, String estado,
        String tipoFuente, UUID fuenteId, String fuenteNombre,
        Instant ultimaActualizacion, Instant recibidoEn, String vigencia,
        Instant ultimaComunicacionValida, String comunicacion,
        List<OrdenActiva> ordenesActivas, boolean conflictoOrdenesActivas,
        String detalleUrl) {

    public record OrdenActiva(UUID id, String codigo, String estado) { }
}
