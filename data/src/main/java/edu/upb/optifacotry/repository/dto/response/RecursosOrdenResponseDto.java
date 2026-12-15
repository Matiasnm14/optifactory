package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class RecursosOrdenResponseDto {
    private RecursosOrdenResponseDto() {
    }

    public record Asignacion(UUID id, String persona, String operacion, Integer secuencia, String linea,
                             Instant inicio, Instant fin) {
    }

    public record Reserva(UUID id, String material, String codigoMaterial, String unidad, String almacen,
                          boolean conLote, String lote, BigDecimal cantidad, String estado) {
    }

    public record Parada(UUID id, UUID maquinaId, String maquina, String codigoMaquina, String linea, String causa,
                         String descripcion, Instant inicio, Instant fin, boolean activa, Long duracionSegundos) {
    }
}
