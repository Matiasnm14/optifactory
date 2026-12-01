package edu.upb.optifacotry.repository.dto.response;

import java.util.List;
import java.util.UUID;

public record RequisitosPersonalResponseDto(
        UUID lineaId,
        UUID operacionOrdenId,
        Integer dotacionMinima,
        List<CapacitacionRequerida> capacitaciones
) {
    public record CapacitacionRequerida(UUID capacitacionId, Integer cantidadPersonas) {
    }
}
