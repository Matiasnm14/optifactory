package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ActualizarEstimacionReparacionRequestDto;
import edu.upb.optifacotry.repository.dto.request.EstimacionReparacionRequestDto;
import edu.upb.optifacotry.repository.dto.response.EstimacionReparacionResponseDto;
import edu.upb.optifacotry.repository.entity.EstimacionReparacion;
import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.EstimacionReparacionRepository;
import edu.upb.optifacotry.repository.repos.IntervencionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class EstimacionReparacionService {
    private final EstimacionReparacionRepository repository;
    private final IntervencionRepository intervenciones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public EstimacionReparacionService(EstimacionReparacionRepository repository, IntervencionRepository intervenciones,
            PermisosService permisos, EntidadesJpa entidades) {
        this.repository = repository;
        this.intervenciones = intervenciones;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<EstimacionReparacionResponseDto> findAll(UUID intervencionId, Pageable pageable) {
        var filtro = EstimacionReparacionRepository.visibles(permisos.actorActual().areas());
        if (intervencionId != null) {
            filtro = filtro.and((r, q, c) -> c.equal(r.get("intervencion").get("id"), intervencionId));
        }
        return repository.findAll(filtro, pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public EstimacionReparacionResponseDto findById(UUID id) {
        return toResponse(obtenerVisible(id, permisos.actorActual().areas()));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public EstimacionReparacionResponseDto create(EstimacionReparacionRequestDto request) {
        var actor = permisos.actorActual();
        comprobarVisible(request.intervencionId(), actor.areas());
        Intervencion intervencion = entidades.bloquear(Intervencion.class, request.intervencionId());
        comprobarVisible(request.intervencionId(), actor.areas());
        if (repository.findFirstByIntervencion_IdOrderByRevisionDesc(request.intervencionId()).isPresent()) {
            throw new ConflictException("La intervención ya tiene una estimación; actualice la versión vigente.");
        }
        return registrar(intervencion, request.finalizacionEstimada(), request.motivo(), actor.usuarioId());
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public EstimacionReparacionResponseDto update(UUID id, ActualizarEstimacionReparacionRequestDto request) {
        var actor = permisos.actorActual();
        EstimacionReparacion anterior = obtenerVisible(id, actor.areas());
        UUID intervencionId = entidades.id(anterior.getIntervencion());
        Intervencion intervencion = entidades.bloquear(Intervencion.class, intervencionId);
        comprobarVisible(intervencionId, actor.areas());
        EstimacionReparacion vigente = repository.findFirstByIntervencion_IdOrderByRevisionDesc(intervencionId)
                .orElseThrow(() -> new ResourceNotFoundException(id));
        if (!vigente.getId().equals(id)) {
            throw new ConflictException("La estimación cambió; consulte la versión vigente antes de actualizarla.");
        }
        if (Objects.equals(vigente.getFinalizacionEstimada(), request.finalizacionEstimada())) {
            throw new ConflictException("La nueva fecha debe ser distinta de la estimación vigente.");
        }
        return registrar(intervencion, request.finalizacionEstimada(), request.motivo(), actor.usuarioId());
    }

    private EstimacionReparacionResponseDto registrar(Intervencion intervencion, Instant fecha, String motivo, UUID usuarioId) {
        var nueva = new EstimacionReparacion();
        nueva.setIntervencion(intervencion);
        nueva.setFinalizacionEstimada(fecha);
        nueva.setMotivo(motivo == null ? null : motivo.strip());
        nueva.setAutor(entidades.referencia(Usuario.class, usuarioId));
        nueva.setRegistradaEn(Instant.now());
        repository.saveAndFlush(nueva);
        entidades.refrescar(nueva);
        return toResponse(nueva);
    }

    private EstimacionReparacion obtenerVisible(UUID id, Set<UUID> areas) {
        var filtro = EstimacionReparacionRepository.visibles(areas);
        return repository.findOne(filtro.and((r, q, c) -> c.equal(r.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    private void comprobarVisible(UUID id, Set<UUID> areas) {
        if (!intervenciones.exists(IntervencionRepository.visibles(areas).and((r, q, c) -> c.equal(r.get("id"), id)))) {
            throw new ResourceNotFoundException(id);
        }
    }

    private EstimacionReparacionResponseDto toResponse(EstimacionReparacion entidad) {
        return new EstimacionReparacionResponseDto(entidad.getId(), entidades.id(entidad.getIntervencion()),
                entidad.getRevision(), entidad.getFinalizacionEstimada(), entidad.getMotivo(),
                entidades.id(entidad.getAutor()), entidad.getRegistradaEn());
    }
}
