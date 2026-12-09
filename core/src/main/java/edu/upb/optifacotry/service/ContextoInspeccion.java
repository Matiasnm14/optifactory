package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.Inspeccion;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.service.exception.ConflictException;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

@Component
class ContextoInspeccion {

    static final String PENDIENTE = "PENDIENTE";

    private final EntidadesJpa entidades;

    ContextoInspeccion(EntidadesJpa entidades) {
        this.entidades = entidades;
    }

    Inspeccion bloquearParaEditar(UUID id, Set<UUID> areas) {
        var inspeccion = entidades.bloquear(Inspeccion.class, id);
        verificarAreas(inspeccion, areas);
        if (!inspeccion.isRegistroPorMuestras() || !PENDIENTE.equals(inspeccion.getEstado())) {
            throw new ConflictException("Solo se pueden modificar inspecciones pendientes registradas por muestras.");
        }
        return inspeccion;
    }

    void verificarAreas(Inspeccion inspeccion, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var operacion = operacionOrigen(inspeccion);
            return AmbitoAreas.presentes(area(inspeccion.getOrden()), area(operacion == null ? null : operacion.getOrden()));
        });
    }

    static OperacionOrden operacionOrigen(Inspeccion inspeccion) {
        return inspeccion.getLote() == null ? null : inspeccion.getLote().getOperacionOrigen();
    }

    private UUID area(OrdenProduccion orden) {
        return orden == null ? null : entidades.id(orden.getArea());
    }
}
