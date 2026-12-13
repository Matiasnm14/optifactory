package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static edu.upb.optifacotry.repository.repos.OrdenProduccionRepository.ESTADOS_OCUPACION;

@Component
class CoberturaOrdenesVigentes {

    private final EntidadesJpa entidades;
    private final LineaRepository lineas;
    private final OrdenProduccionRepository ordenes;

    CoberturaOrdenesVigentes(EntidadesJpa entidades, LineaRepository lineas, OrdenProduccionRepository ordenes) {
        this.entidades = entidades;
        this.lineas = lineas;
        this.ordenes = ordenes;
    }

    Map<UUID, Linea> bloquearLineas(UUID... ids) {
        return bloquearLineas(AmbitoAreas.presentes(ids));
    }

    Map<UUID, Linea> bloquearLineas(Iterable<UUID> ids) {
        var ordenadas = new TreeSet<UUID>();
        ids.forEach(ordenadas::add);
        var bloqueadas = new HashMap<UUID, Linea>();
        try {
            // Usa el bloqueo de la confirmación y un orden común cuando intervienen dos líneas.
            for (UUID id : ordenadas) {
                var linea = entidades.bloquear(Linea.class, id);
                entidades.refrescar(linea);
                bloqueadas.put(id, linea);
            }
        } catch (ResourceNotFoundException exception) {
            throw new ConflictException("La operación requiere una referencia existente.");
        }
        return bloqueadas;
    }

    List<Asignacion> enLinea(Linea linea) {
        UUID id = entidades.id(linea);
        UUID area = entidades.id(linea.getArea());
        return ordenes.versionesVigentesEnLinea(id, ESTADOS_OCUPACION).stream()
                .map(version -> new Asignacion(id, area, version))
                .filter(this::esCompatible)
                .toList();
    }

    List<Asignacion> deVersionEnLinea(Linea linea, UUID version) {
        if (linea == null || version == null || !ordenes.existsByLinea_IdAndVersion_IdAndEstadoIn(
                entidades.id(linea), version, ESTADOS_OCUPACION)) {
            return List.of();
        }
        var asignacion = new Asignacion(entidades.id(linea), entidades.id(linea.getArea()), version);
        return esCompatible(asignacion) ? List.of(asignacion) : List.of();
    }

    List<Asignacion> enVersiones(Set<UUID> versiones) {
        if (versiones.isEmpty()) return List.of();
        var bloqueadas = bloquearLineas(ordenes.lineasVigentesDeVersiones(versiones, ESTADOS_OCUPACION));
        return bloqueadas.values().stream()
                .flatMap(linea -> enLinea(linea).stream())
                .filter(asignacion -> versiones.contains(asignacion.version()))
                .toList();
    }

    void verificar(List<Asignacion> asignaciones) {
        if (asignaciones.stream().anyMatch(asignacion -> !esCompatible(asignacion))) {
            throw new ConflictException("El cambio dejaría una orden vigente sin cobertura de operaciones en su línea.");
        }
    }

    private boolean esCompatible(Asignacion asignacion) {
        return lineas.findCompatibleConVersion(asignacion.area(), asignacion.version(), asignacion.linea()).isPresent();
    }

    record Asignacion(UUID linea, UUID area, UUID version) {
    }
}
