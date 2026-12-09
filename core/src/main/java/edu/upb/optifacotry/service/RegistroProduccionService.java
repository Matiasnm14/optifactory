package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.RegistroProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.response.RegistroProduccionResponseDto;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.RegistroProduccion;
import edu.upb.optifacotry.repository.entity.Turno;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.RegistroProduccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class RegistroProduccionService {

    private final RegistroProduccionRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public RegistroProduccionService(RegistroProduccionRepository repository,
                                     PermisosService permisos,
                                     EntidadesJpa entidades) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<RegistroProduccionResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                RegistroProduccionRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public RegistroProduccionResponseDto findById(UUID id) {
        var filtro = RegistroProduccionRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION')")
    @Transactional
    public RegistroProduccionResponseDto create(RegistroProduccionRequestDto request) {
        var actor = permisos.actorActual();
        var operacion = entidades.bloquear(OperacionOrden.class, request.operacionOrdenId());
        UUID ordenId = entidades.id(operacion.getOrden());
        if (ordenId == null) {
            throw new ConflictException("La operación requiere una orden de producción.");
        }
        var orden = entidades.bloquear(OrdenProduccion.class, ordenId);
        AmbitoAreas.verificar(actor.areas(), () -> AmbitoAreas.presentes(entidades.id(orden.getArea())));
        UUID lineaId = entidades.id(orden.getLinea());
        if (lineaId == null) {
            throw new ConflictException("La orden debe tener una línea asignada para registrar el avance.");
        }
        if (request.lineaId() != null && !lineaId.equals(request.lineaId())) {
            throw new InvalidRequestException("La línea indicada no coincide con la línea de la orden.");
        }

        RegistroProduccion entidad = new RegistroProduccion();
        entidad.setOperacionOrden(operacion);
        entidad.setLinea(orden.getLinea());
        entidad.setTurno(entidades.referencia(Turno.class, request.turnoId()));
        entidad.setTotal(request.total());
        entidad.setAceptadas(request.aceptadas());
        entidad.setRechazadas(request.rechazadas());
        entidad.setPendientes(request.pendientes());
        entidad.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        entidad.setRegistradoEn(Instant.now());
        entidad.setClaveOperacion(request.claveOperacion());
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("denyAll()")
    public RegistroProduccionResponseDto update(UUID id, RegistroProduccionRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    private RegistroProduccionResponseDto toResponse(RegistroProduccion entity) {
        return new RegistroProduccionResponseDto(
            entity.getId(),
            entidades.id(entity.getOperacionOrden()),
            entidades.id(entity.getLinea()),
            entidades.id(entity.getTurno()),
            entity.getTotal(),
            entity.getAceptadas(),
            entity.getRechazadas(),
            entity.getPendientes(),
            entidades.id(entity.getResponsable()),
            entity.getRegistradoEn(),
            entity.getClaveOperacion()
        );
    }
}
