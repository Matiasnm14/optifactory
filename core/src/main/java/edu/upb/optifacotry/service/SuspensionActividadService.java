package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.RegistrarSuspensionRequestDto;
import edu.upb.optifacotry.repository.dto.request.SuspensionActividadRequestDto;
import edu.upb.optifacotry.repository.dto.response.SuspensionActividadResponseDto;
import edu.upb.optifacotry.repository.entity.Area;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.ReporteSeguridad;
import edu.upb.optifacotry.repository.entity.SuspensionActividad;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AreaRepository;
import edu.upb.optifacotry.repository.repos.SuspensionActividadRepository;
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
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class SuspensionActividadService {

    private final SuspensionActividadRepository repository;
    private final AreaRepository areas;
    private final AuditoriaSeguridad auditoria;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final BloqueoSeguridadArea bloqueoSeguridad;

    public SuspensionActividadService(SuspensionActividadRepository repository, AreaRepository areas,
                                      AuditoriaSeguridad auditoria,
                                      PermisosService permisos,
                                      EntidadesJpa entidades, BloqueoSeguridadArea bloqueoSeguridad) {
        this.repository = repository;
        this.areas = areas;
        this.auditoria = auditoria;
        this.permisos = permisos;
        this.entidades = entidades;
        this.bloqueoSeguridad = bloqueoSeguridad;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SEGURIDAD_INDUSTRIAL')")
    @Transactional(readOnly = true)
    public Page<SuspensionActividadResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                SuspensionActividadRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SEGURIDAD_INDUSTRIAL')")
    @Transactional(readOnly = true)
    public SuspensionActividadResponseDto findById(UUID id) {
        var filtro = SuspensionActividadRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SEGURIDAD_INDUSTRIAL')")
    @Transactional
    public SuspensionActividadResponseDto suspender(UUID reporteId, RegistrarSuspensionRequestDto request) {
        var actor = permisos.actorActual();
        var reporte = bloquearReporte(reporteId, actor.areas());
        var alcance = resolverAlcance(request);
        UUID areaId = entidades.id(alcance.area());
        UUID lineaId = entidades.id(alcance.linea());
        UUID operacionId = entidades.id(alcance.operacion());
        AmbitoAreas.verificar(actor.areas(), () -> AmbitoAreas.presentes(areaId));
        bloqueoSeguridad.bloquear(areaId);
        if (repository.exists(SuspensionActividadRepository.activaEn(reporteId, areaId, lineaId, operacionId))) {
            throw new ConflictException("El reporte ya tiene una suspensión vigente para ese alcance.");
        }

        var usuario = entidades.referencia(Usuario.class, actor.usuarioId());
        var fecha = ahora();
        var suspension = new SuspensionActividad();
        suspension.setReporte(reporte);
        suspension.setArea(alcance.area());
        suspension.setLinea(alcance.linea());
        suspension.setOperacionOrden(alcance.operacion());
        suspension.setMotivo(request.motivo().strip());
        suspension.setInicio(fecha);
        suspension.setSuspendidoPor(usuario);
        var guardada = repository.save(suspension);

        String anterior = reporte.getEstado();
        reporte.setEstado("SUSPENDIDO");
        auditoria.registrarSuspension(guardada, AuditoriaSeguridad.SUSPENDER, usuario, fecha, anterior);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SEGURIDAD_INDUSTRIAL')")
    @Transactional
    public SuspensionActividadResponseDto reanudar(UUID reporteId, UUID suspensionId) {
        var actor = permisos.actorActual();
        var reporte = bloquearReporte(reporteId, actor.areas());
        var suspension = entidades.bloquear(SuspensionActividad.class, suspensionId);
        if (!reporteId.equals(entidades.id(suspension.getReporte()))) {
            throw new ResourceNotFoundException(suspensionId);
        }
        verificarAlcance(suspension, actor.areas());
        if (suspension.getReanudadoEn() != null || suspension.getReanudadoPor() != null) {
            throw new ConflictException("La suspensión ya tiene una reanudación registrada.");
        }

        var usuario = entidades.referencia(Usuario.class, actor.usuarioId());
        Instant fecha = ahora();
        if (suspension.getInicio() != null && fecha.isBefore(suspension.getInicio())) {
            throw new ConflictException("La suspensión todavía no ha comenzado.");
        }
        suspension.setReanudadoEn(fecha);
        suspension.setReanudadoPor(usuario);
        repository.flush();

        String anterior = reporte.getEstado();
        reporte.setEstado(repository.existsByReporte_IdAndReanudadoEnIsNull(reporteId) ? "SUSPENDIDO" : "REANUDADO");
        auditoria.registrarSuspension(suspension, AuditoriaSeguridad.REANUDAR, usuario, fecha, anterior);
        return toResponse(suspension);
    }

    @PreAuthorize("denyAll()")
    public SuspensionActividadResponseDto create(SuspensionActividadRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public SuspensionActividadResponseDto update(UUID id, SuspensionActividadRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    private ReporteSeguridad bloquearReporte(UUID reporteId, Set<UUID> areasAutorizadas) {
        // Todas las transiciones de un reporte toman primero el mismo bloqueo.
        var reporte = entidades.bloquear(ReporteSeguridad.class, reporteId);
        AmbitoAreas.verificar(areasAutorizadas, () -> AmbitoAreas.presentes(entidades.id(reporte.getArea())));
        return reporte;
    }

    private Alcance resolverAlcance(RegistrarSuspensionRequestDto request) {
        if (Stream.of(request.areaId(), request.lineaId(), request.operacionOrdenId()).filter(Objects::nonNull).count() != 1) {
            throw new InvalidRequestException("Indique solo un área, una línea o una actividad para la suspensión.");
        }
        if (request.operacionOrdenId() != null) {
            return alcanceDeOperacion(request.operacionOrdenId());
        }
        if (request.lineaId() != null) {
            return alcanceDeLinea(request.lineaId(), null);
        }
        var area = areas.findById(request.areaId()).orElseThrow(() -> new ResourceNotFoundException(request.areaId()));
        return new Alcance(area, null, null);
    }

    private Alcance alcanceDeOperacion(UUID operacionId) {
        var operacion = entidades.bloquear(OperacionOrden.class, operacionId);
        UUID ordenId = entidades.id(operacion.getOrden());
        if (ordenId == null) {
            throw new InvalidRequestException("La actividad debe pertenecer a una orden con línea asignada.");
        }
        var orden = entidades.bloquear(OrdenProduccion.class, ordenId);
        UUID lineaId = entidades.id(orden.getLinea());
        if (lineaId == null) {
            throw new InvalidRequestException("La actividad debe pertenecer a una orden con línea asignada.");
        }
        return alcanceDeLinea(lineaId, operacion);
    }

    private Alcance alcanceDeLinea(UUID lineaId, OperacionOrden operacion) {
        var linea = entidades.bloquear(Linea.class, lineaId);
        if (linea.getArea() == null) {
            throw new InvalidRequestException("La línea del alcance debe tener asignada un área.");
        }
        return new Alcance(linea.getArea(), linea, operacion);
    }

    private void verificarAlcance(SuspensionActividad suspension, Set<UUID> areasAutorizadas) {
        UUID operacionId = entidades.id(suspension.getOperacionOrden());
        var linea = suspension.getLinea();
        AmbitoAreas.verificar(areasAutorizadas, () -> {
            Alcance actual = null;
            if (operacionId != null) {
                actual = alcanceDeOperacion(operacionId);
            } else if (linea != null) {
                actual = alcanceDeLinea(entidades.id(linea), null);
            }
            return AmbitoAreas.presentes(entidades.id(suspension.getArea()),
                    linea == null ? null : entidades.id(linea.getArea()),
                    actual == null ? null : entidades.id(actual.area()));
        });
    }

    private static Instant ahora() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private SuspensionActividadResponseDto toResponse(SuspensionActividad entity) {
        return new SuspensionActividadResponseDto(
            entity.getId(),
            entidades.id(entity.getReporte()),
            entidades.id(entity.getArea()),
            entidades.id(entity.getLinea()),
            entidades.id(entity.getOperacionOrden()),
            entity.getMotivo(),
            entity.getInicio(),
            entidades.id(entity.getSuspendidoPor()),
            entity.getReanudadoEn(),
            entidades.id(entity.getReanudadoPor())
        );
    }

    private record Alcance(Area area, Linea linea, OperacionOrden operacion) {
    }
}
