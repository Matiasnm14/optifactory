package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.CompletarIntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.response.CambioEstadoIntervencionResponseDto;
import edu.upb.optifacotry.repository.dto.response.HistorialEstadoIntervencionResponseDto;
import edu.upb.optifacotry.repository.entity.HistorialEstadoIntervencion;
import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.HistorialEstadoIntervencionRepository;
import edu.upb.optifacotry.repository.repos.IntervencionRepository;
import edu.upb.optifacotry.repository.repos.TrabajoIntervencionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Service
public class CambioEstadoIntervencionService {
    private final IntervencionRepository intervenciones;
    private final TrabajoIntervencionRepository trabajos;
    private final HistorialEstadoIntervencionRepository historial;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public CambioEstadoIntervencionService(IntervencionRepository intervenciones, TrabajoIntervencionRepository trabajos,
            HistorialEstadoIntervencionRepository historial, PermisosService permisos, EntidadesJpa entidades) {
        this.intervenciones = intervenciones;
        this.trabajos = trabajos;
        this.historial = historial;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public CambioEstadoIntervencionResponseDto esperar(UUID id) {
        return cambiarEstado(id, EstadoIntervencion.EN_ESPERA, null);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public CambioEstadoIntervencionResponseDto reanudar(UUID id) {
        return cambiarEstado(id, EstadoIntervencion.EN_CURSO, null);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public CambioEstadoIntervencionResponseDto completar(UUID id, CompletarIntervencionRequestDto request) {
        return cambiarEstado(id, EstadoIntervencion.COMPLETADA, request);
    }

    private CambioEstadoIntervencionResponseDto cambiarEstado(UUID id, EstadoIntervencion destino,
            CompletarIntervencionRequestDto request) {
        var actor = permisos.actorActual();
        comprobarVisible(id, actor.areas());
        Intervencion intervencion = entidades.bloquear(Intervencion.class, id);
        comprobarVisible(id, actor.areas());
        EstadoIntervencion anterior;
        try {
            anterior = EstadoIntervencion.valueOf(intervencion.getEstado());
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new ConflictException("La intervención tiene un estado histórico que no permite esta transición.");
        }
        if (!anterior.puedeTransicionarA(destino)) {
            throw new ConflictException("La transición de estado solicitada no está permitida.");
        }
        if (destino == EstadoIntervencion.COMPLETADA) {
            if (!trabajos.existsByIntervencion_Id(id)) {
                throw new ConflictException("Debe registrarse trabajo de mantenimiento antes de completar la intervención.");
            }
            intervencion.setVerificacion(request.verificacion().strip());
            intervencion.setResultado(request.resultado().strip());
        }
        Instant fecha = Instant.now();
        intervencion.setEstado(destino.name());
        var cambio = new HistorialEstadoIntervencion();
        cambio.setIntervencion(intervencion);
        cambio.setEstadoAnterior(anterior.name());
        cambio.setEstadoNuevo(destino.name());
        cambio.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        cambio.setCambiadoEn(fecha);
        historial.saveAndFlush(cambio);
        intervenciones.flush();
        return new CambioEstadoIntervencionResponseDto(id, anterior.name(), destino.name(),
                intervencion.getVerificacion(), intervencion.getResultado(), actor.usuarioId(), fecha);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<HistorialEstadoIntervencionResponseDto> historial(UUID id, Pageable pageable) {
        var actor = permisos.actorActual();
        comprobarVisible(id, actor.areas());
        Pageable ordenado = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(
                Sort.Order.desc("cambiadoEn"), Sort.Order.desc("ordenEmpate"), Sort.Order.desc("id")));
        return historial.findAll(HistorialEstadoIntervencionRepository.visibles(actor.areas())
                .and((r, q, c) -> c.equal(r.get("intervencion").get("id"), id)), ordenado)
                .map(e -> new HistorialEstadoIntervencionResponseDto(e.getId(), id, e.getEstadoAnterior(),
                        e.getEstadoNuevo(), entidades.id(e.getResponsable()), e.getCambiadoEn()));
    }

    private void comprobarVisible(UUID id, Set<UUID> areas) {
        if (!intervenciones.exists(IntervencionRepository.visibles(areas)
                .and((r, q, c) -> c.equal(r.get("id"), id)))) {
            throw new ResourceNotFoundException(id);
        }
    }
}
