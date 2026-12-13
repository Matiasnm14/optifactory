package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.OrdenProduccionResponseDto;
import edu.upb.optifacotry.repository.entity.EventoOrden;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.EventoOrdenRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.SuspensionActividadRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.LineaCompartidaException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.JsonNodeFactory;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Service
@PreAuthorize("@permisosService.tieneAlgunRol('OPERACION')")
public class EjecucionOrdenService {
    private static final String EN_PRODUCCION = "EN_PRODUCCION";
    static final List<String> TIPOS_EVENTO = Arrays.stream(Accion.values()).map(Accion::name).toList();

    private final OrdenProduccionRepository ordenes;
    private final EventoOrdenRepository eventos;
    private final SuspensionActividadRepository suspensiones;
    private final BloqueoSeguridadArea bloqueoSeguridad;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final OrdenProduccionService consultas;

    public EjecucionOrdenService(OrdenProduccionRepository ordenes, EventoOrdenRepository eventos,
                                 SuspensionActividadRepository suspensiones, BloqueoSeguridadArea bloqueoSeguridad,
                                 PermisosService permisos, EntidadesJpa entidades, OrdenProduccionService consultas) {
        this.ordenes = ordenes;
        this.eventos = eventos;
        this.suspensiones = suspensiones;
        this.bloqueoSeguridad = bloqueoSeguridad;
        this.permisos = permisos;
        this.entidades = entidades;
        this.consultas = consultas;
    }

    @Transactional
    public Transicion iniciar(UUID ordenId, long revisionEsperada, UUID lineaConfirmadaId) {
        return ejecutar(ordenId, Accion.INICIAR, null, revisionEsperada, lineaConfirmadaId);
    }

    @Transactional
    public Transicion pausar(UUID ordenId, String motivo, long revisionEsperada) {
        if (motivo != null && motivo.length() > 2000) {
            throw new InvalidRequestException("El motivo debe tener como máximo 2000 caracteres.");
        }
        return ejecutar(ordenId, Accion.PAUSAR, TextoVisible.exigir(motivo, "motivo"), revisionEsperada, null);
    }

    @Transactional
    public Transicion reanudar(UUID ordenId, long revisionEsperada, UUID lineaConfirmadaId) {
        return ejecutar(ordenId, Accion.REANUDAR, null, revisionEsperada, lineaConfirmadaId);
    }

    private Transicion ejecutar(UUID ordenId, Accion accion, String motivo, long revisionEsperada,
                               UUID lineaConfirmadaId) {
        if (revisionEsperada < 0) {
            throw new InvalidRequestException("La revisión de ejecución debe ser mayor o igual a cero.");
        }
        var alcance = permisos.actorActual().areas();
        if (alcance.isEmpty()) {
            throw new ResourceNotFoundException(ordenId);
        }
        var orden = ordenes.bloquearVisible(ordenId, alcance)
                .orElseThrow(() -> new ResourceNotFoundException(ordenId));
        UUID areaId = entidades.id(orden.getArea());
        UUID lineaId = entidades.id(orden.getLinea());
        boolean entraEnProduccion = accion != Accion.PAUSAR;
        Linea linea = null;
        if (entraEnProduccion) {
            // La programación también bloquea la orden antes de la línea.
            if (lineaId != null) {
                linea = entidades.bloquear(Linea.class, lineaId);
                entidades.refrescar(linea);
            }
            // Seguridad Industrial toma este bloqueo después de fijar el alcance de la suspensión.
            bloqueoSeguridad.bloquear(areaId);
        }

        var actor = permisos.actorActualParaEscritura();
        if (!actor.roles().contains("OPERACION")) {
            throw new ForbiddenOperationException("Se requiere el rol de Operación.");
        }
        if (!actor.areas().contains(areaId)) {
            throw new ResourceNotFoundException(ordenId);
        }
        long revisionActual = eventos.countByOrden_IdAndTipoIn(ordenId, TIPOS_EVENTO);
        if (revisionEsperada != revisionActual) {
            throw new ConflictException("La ejecución de la orden cambió. Consultá el estado actual antes de volver a actuar.");
        }
        if (!accion.origen.equals(orden.getEstado())) {
            throw new ConflictException("La acción requiere una orden en estado " + accion.origen + ".");
        }
        boolean lineaCompartida = false;
        if (entraEnProduccion) {
            verificarDisponibilidad(ordenId, areaId, linea);
            if (lineaConfirmadaId != null && !lineaConfirmadaId.equals(lineaId)) {
                throw new LineaCompartidaException(lineaId, "La línea de la orden cambió. Confirmá la línea actual antes de continuar.");
            }
            // El bloqueo de línea serializa los inicios y reanudaciones de distintas órdenes.
            lineaCompartida = ordenes.existsByLinea_IdAndEstadoAndIdNot(lineaId, EN_PRODUCCION, ordenId);
            if (lineaCompartida && lineaConfirmadaId == null) {
                throw new LineaCompartidaException(lineaId,
                        "Ya hay otra orden en producción en esta línea. Confirmá que la máquina que vas a usar esté libre.");
            }
        }

        orden.setEstado(accion.destino);
        var evento = new EventoOrden();
        evento.setOrden(orden);
        evento.setTipo(accion.name());
        evento.setEstadoAnterior(accion.origen);
        evento.setEstadoNuevo(accion.destino);
        evento.setMotivo(motivo);
        if (lineaCompartida) {
            evento.setDetalle(JsonNodeFactory.instance.objectNode()
                    .put("lineaCompartidaConfirmada", true).put("lineaId", lineaId.toString()));
        }
        evento.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        evento.setOcurridoEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        eventos.save(evento);
        return new Transicion(consultas.toResponse(orden), revisionActual + 1);
    }

    private void verificarDisponibilidad(UUID ordenId, UUID areaId, Linea linea) {
        if (linea == null || !areaId.equals(entidades.id(linea.getArea())) || !Boolean.TRUE.equals(linea.getActivo())) {
            throw new ConflictException("La orden requiere una línea activa de su área.");
        }
        if (suspensiones.existeSuspensionParaOrden(ordenId, areaId, linea.getId())) {
            throw new ConflictException("Existe una suspensión de seguridad vigente para la orden.");
        }
    }

    public record Transicion(OrdenProduccionResponseDto orden, long revisionEjecucion) {
    }

    private enum Accion {
        INICIAR("PROGRAMADA", EN_PRODUCCION),
        PAUSAR(EN_PRODUCCION, "PAUSADA"),
        REANUDAR("PAUSADA", EN_PRODUCCION);

        private final String origen;
        private final String destino;

        Accion(String origen, String destino) {
            this.origen = origen;
            this.destino = destino;
        }
    }
}
