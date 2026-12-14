package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CalidadLoteResponseDto(List<Inspeccion> inspecciones, List<Incidencia> incidencias) {
    public record Inspeccion(UUID id, String alcance, String estado, Instant realizadaEn, Integer cantidadMuestras) {}
    public record Incidencia(UUID id, String alcance, String tipo, String descripcion, Instant fecha) {}
}
