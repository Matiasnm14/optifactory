package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.AsignacionPersonalRequestDto;
import edu.upb.optifacotry.repository.dto.response.AsignacionPersonalResponseDto;
import edu.upb.optifacotry.repository.dto.response.ConflictosAsignacionPersonalResponseDto;
import edu.upb.optifacotry.repository.dto.response.RegistroAsignacionPersonalResponseDto;
import edu.upb.optifacotry.repository.entity.AsignacionPersonal;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.Persona;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AsignacionPersonalRepository;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OperacionOrdenRepository;
import edu.upb.optifacotry.repository.repos.PersonaRepository;
import edu.upb.optifacotry.service.exception.AsignacionPersonalConflictoException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

@Service
public class AsignacionPersonalService {

    private final AsignacionPersonalRepository repository;
    private final PersonaRepository personas;
    private final LineaRepository lineas;
    private final OperacionOrdenRepository operaciones;
    private final ConflictosAsignacionPersonal conflictos;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public AsignacionPersonalService(AsignacionPersonalRepository repository,
                                     PersonaRepository personas, LineaRepository lineas,
                                     OperacionOrdenRepository operaciones, ConflictosAsignacionPersonal conflictos,
                                     PermisosService permisos, EntidadesJpa entidades) {
        this.repository = repository;
        this.personas = personas;
        this.lineas = lineas;
        this.operaciones = operaciones;
        this.conflictos = conflictos;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<AsignacionPersonalResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                AsignacionPersonalRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public AsignacionPersonalResponseDto findById(UUID id) {
        var filtro = AsignacionPersonalRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConflictosAsignacionPersonalResponseDto evaluar(AsignacionPersonalRequestDto request) {
        var intervalo = intervalo(request);
        var areas = permisos.actorActual().areas();
        var persona = personas.findById(request.personaId())
                .orElseThrow(() -> new ResourceNotFoundException(request.personaId()));
        AmbitoAreas.verificar(areas, () -> AmbitoAreas.dePersona(persona));
        var destino = destino(request, areas, false);
        return conflictos.evaluar(persona, destino.linea(), intervalo);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RegistroAsignacionPersonalResponseDto create(AsignacionPersonalRequestDto request) {
        var intervalo = intervalo(request);
        var actor = permisos.actorActual();
        var destino = destino(request, actor.areas(), true);
        // El bloqueo de la persona serializa también las asignaciones a líneas diferentes.
        var persona = entidades.bloquear(Persona.class, request.personaId());
        AmbitoAreas.verificar(actor.areas(), () -> AmbitoAreas.dePersona(persona));

        var evaluacion = conflictos.evaluar(persona, destino.linea(), intervalo);
        if (!evaluacion.puedeGuardar()) {
            throw new AsignacionPersonalConflictoException(evaluacion);
        }

        var asignacion = new AsignacionPersonal();
        asignacion.setPersona(persona);
        asignacion.setLinea(destino.linea());
        asignacion.setOperacionOrden(destino.operacion());
        asignacion.setInicio(intervalo.desde());
        asignacion.setFin(intervalo.hasta());
        asignacion.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        var guardada = repository.saveAndFlush(asignacion);
        return new RegistroAsignacionPersonalResponseDto(toResponse(guardada), evaluacion.advertencias());
    }

    @PreAuthorize("denyAll()")
    public AsignacionPersonalResponseDto update(UUID id, AsignacionPersonalRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    private static IntervaloConsulta intervalo(AsignacionPersonalRequestDto request) {
        return new IntervaloConsulta(request.inicio().truncatedTo(ChronoUnit.MICROS),
                request.fin().truncatedTo(ChronoUnit.MICROS));
    }

    private Destino destino(AsignacionPersonalRequestDto request, Set<UUID> areas, boolean bloquear) {
        if (request.operacionOrdenId() != null) {
            var operacionId = request.operacionOrdenId();
            var operacion = bloquear ? entidades.bloquear(OperacionOrden.class, operacionId)
                    : operaciones.findById(operacionId).orElseThrow(() -> new ResourceNotFoundException(operacionId));
            var orden = operacion.getOrden();
            if (bloquear && orden != null) {
                orden = entidades.bloquear(OrdenProduccion.class, entidades.id(orden));
            }
            if (orden == null || orden.getLinea() == null) {
                throw new ResourceNotFoundException(operacionId);
            }
            Linea linea = orden.getLinea();
            if (bloquear) {
                linea = entidades.bloquear(Linea.class, entidades.id(linea));
            }
            verificarLinea(linea, areas);
            if (request.lineaId() != null && !request.lineaId().equals(entidades.id(linea))) {
                throw new InvalidRequestException("La línea indicada debe coincidir con la línea de la tarea.");
            }
            return new Destino(linea, operacion);
        }
        var lineaId = request.lineaId();
        if (lineaId == null) {
            throw new InvalidRequestException("Indique una línea o una tarea para la asignación.");
        }
        var linea = bloquear ? entidades.bloquear(Linea.class, lineaId)
                : lineas.findById(lineaId).orElseThrow(() -> new ResourceNotFoundException(lineaId));
        verificarLinea(linea, areas);
        return new Destino(linea, null);
    }

    private void verificarLinea(Linea linea, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> AmbitoAreas.presentes(entidades.id(linea.getArea())));
    }

    private AsignacionPersonalResponseDto toResponse(AsignacionPersonal entity) {
        return new AsignacionPersonalResponseDto(
            entity.getId(),
            entidades.id(entity.getPersona()),
            entidades.id(entity.getLinea()),
            entidades.id(entity.getOperacionOrden()),
            entity.getInicio(),
            entity.getFin(),
            entidades.id(entity.getResponsable())
        );
    }

    private record Destino(Linea linea, OperacionOrden operacion) {
    }
}
