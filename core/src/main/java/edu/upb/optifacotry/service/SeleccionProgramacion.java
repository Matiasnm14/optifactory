package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class SeleccionProgramacion {

    private final OrdenProduccionRepository ordenes;
    private final LineaRepository lineas;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    SeleccionProgramacion(OrdenProduccionRepository ordenes, LineaRepository lineas,
                          PermisosService permisos, EntidadesJpa entidades) {
        this.ordenes = ordenes;
        this.lineas = lineas;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    Seleccion consultar(UUID ordenId, UUID lineaId) {
        var visibles = OrdenProduccionRepository.visibles(permisos.actorActual().areas());
        var orden = ordenes.findOne(visibles.and((r, q, c) -> c.equal(r.get("id"), ordenId)))
                .orElseThrow(() -> new ResourceNotFoundException(ordenId));
        UUID areaId = entidades.id(orden.getArea());
        UUID versionId = entidades.id(orden.getVersion());
        return new Seleccion(orden, lineaCompatible(areaId, versionId, lineaId), areaId, versionId);
    }

    Linea lineaCompatible(UUID areaId, UUID versionId, UUID lineaId) {
        if (versionId == null) {
            throw new ConflictException("La orden requiere una versión de producto para consultar la programación.");
        }
        return lineas.findCompatibleConVersion(areaId, versionId, lineaId)
                .orElseThrow(() -> new ConflictException("La línea seleccionada no es compatible con la orden."));
    }

    record Seleccion(OrdenProduccion orden, Linea linea, UUID areaId, UUID versionId) {
    }
}
