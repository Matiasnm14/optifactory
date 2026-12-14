package edu.upb.optifacotry.repository.dto.response;

import java.util.List;
import java.util.UUID;

public record TrazabilidadLoteResponseDto(
        LoteResponseDto lote, Origen origen, List<Maquina> maquinas,
        List<ConsumoLoteResponseDto> materiales, List<ConsumoLoteResponseDto> usos,
        List<Producto> productosAfectados, CalidadLoteResponseDto calidad, List<String> faltantes) {

    public record Origen(UUID ordenId, String codigoOrden, UUID operacionOrdenId, String operacion,
                         UUID lineaId, String linea, String fuenteLinea) {}
    public record Maquina(UUID id, String codigo, String nombre, String vinculo) {}
    public record Producto(UUID loteId, String codigo, UUID ordenId, String codigoOrden,
                           List<UUID> operacionesOrdenIds) {}
}
