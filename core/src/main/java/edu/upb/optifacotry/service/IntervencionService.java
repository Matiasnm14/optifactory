package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.IntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.request.ActualizarAsignacionIntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.response.IntervencionResponseDto;
import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.entity.HistorialEstadoIntervencion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.Persona;
import edu.upb.optifacotry.repository.entity.SolicitudMantenimiento;
import edu.upb.optifacotry.repository.repos.IntervencionRepository;
import edu.upb.optifacotry.repository.repos.HistorialEstadoIntervencionRepository;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import edu.upb.optifacotry.repository.repos.PersonaRepository;
import edu.upb.optifacotry.repository.repos.SolicitudMantenimientoRepository;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;
import java.util.Objects;
import java.time.Instant;

@Service
public class IntervencionService {

    private final IntervencionRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final HistorialEstadoIntervencionRepository historial;
    private final MaquinaRepository maquinas;
    private final PersonaRepository personas;
    private final SolicitudMantenimientoRepository solicitudes;
    private final AuditoriaCambioService auditoria;

    public IntervencionService(IntervencionRepository repository, PermisosService permisos, EntidadesJpa entidades,
                               HistorialEstadoIntervencionRepository historial, MaquinaRepository maquinas,
                               PersonaRepository personas, SolicitudMantenimientoRepository solicitudes,
                               AuditoriaCambioService auditoria) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.historial = historial;
        this.maquinas = maquinas;
        this.personas = personas;
        this.solicitudes = solicitudes;
        this.auditoria = auditoria;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<IntervencionResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                IntervencionRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public IntervencionResponseDto findById(UUID id) {
        var filtro = IntervencionRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public IntervencionResponseDto create(IntervencionRequestDto request) {
        var actor = permisos.actorActual();
        Intervencion entidad = new Intervencion();
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        validarAsignacion(request);
        if (request.estado() != null || request.diagnostico() != null || request.actividades() != null
                || request.resultado() != null || request.verificacion() != null
                || request.inicioIndisponibilidad() != null || request.finIndisponibilidad() != null
                || request.ventanaConfirmada() != null) {
            throw new InvalidRequestException("El alta solo admite los datos de asignación; el estado lo determina el servidor.");
        }
        entidad.setPrioridad(request.prioridad().strip());
        entidad.setEstado(EstadoIntervencion.ASIGNADA.name());
        var guardada = repository.saveAndFlush(entidad);
        Instant fecha = Instant.now();
        Usuario responsable = entidades.referencia(Usuario.class, actor.usuarioId());
        registrarEstado(guardada, null, EstadoIntervencion.PENDIENTE, responsable, fecha);
        registrarEstado(guardada, EstadoIntervencion.PENDIENTE, EstadoIntervencion.ASIGNADA, responsable, fecha);
        historial.flush();
        entidades.refrescar(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public IntervencionResponseDto update(UUID id, ActualizarAsignacionIntervencionRequestDto request) {
        var actor = permisos.actorActual();
        Intervencion entidad = entidades.bloquear(Intervencion.class, id);
        verificarAreas(entidad, actor.areas());
        if (!EstadoIntervencion.ASIGNADA.name().equals(entidad.getEstado())) {
            throw new ConflictException("Solo se pueden editar los datos de una intervención asignada.");
        }
        Persona tecnico = obtenerTecnico(request.tecnicoId(), actor.areas());
        var anterior = toResponse(entidad);
        entidad.setTecnico(tecnico);
        entidad.setPrioridad(request.prioridad().strip());
        entidad.setFechaObjetivo(request.fechaObjetivo());
        verificarAreas(entidad, actor.areas());
        repository.flush();
        var actual = toResponse(entidad);
        if (!Objects.equals(anterior.tecnicoId(), actual.tecnicoId())
                || !Objects.equals(anterior.prioridad(), actual.prioridad())
                || !Objects.equals(anterior.fechaObjetivo(), actual.fechaObjetivo())) {
            auditoria.auditarCambioDeCatalogo("intervenciones", id, "ACTUALIZAR_ASIGNACION", anterior, actual);
        }
        return actual;
    }

    private void validarAsignacion(IntervencionRequestDto request) {
        if (request.maquinaId() == null || request.solicitudId() == null || request.tecnicoId() == null
                || request.prioridad() == null || request.prioridad().isBlank() || request.fechaObjetivo() == null) {
            throw new InvalidRequestException("La intervención requiere máquina, solicitud, técnico, prioridad y fecha objetivo.");
        }
        Maquina maquina = maquinas.findById(request.maquinaId())
                .orElseThrow(() -> new ConflictException("La máquina indicada no existe."));
        AmbitoAreas.verificar(permisos.actorActual().areas(), () -> {
            var linea = maquina.getLinea();
            return AmbitoAreas.presentes(entidades.id(linea == null ? null : linea.getArea()));
        });
        obtenerTecnico(request.tecnicoId(), permisos.actorActual().areas());
        SolicitudMantenimiento solicitud = solicitudes.findById(request.solicitudId())
                .orElseThrow(() -> new ConflictException("La solicitud indicada no existe."));
        UUID maquinaSolicitud = entidades.id(solicitud.getMaquina());
        UUID maquinaParada = solicitud.getParada() == null ? null : entidades.id(solicitud.getParada().getMaquina());
        if ((maquinaSolicitud == null && maquinaParada == null)
                || (maquinaSolicitud != null && !maquinaSolicitud.equals(request.maquinaId()))
                || (maquinaParada != null && !maquinaParada.equals(request.maquinaId()))) {
            throw new InvalidRequestException("La solicitud y su parada deben corresponder a la máquina de la intervención.");
        }
    }

    private Persona obtenerTecnico(UUID id, Set<UUID> areas) {
        Persona tecnico = personas.findById(id)
                .orElseThrow(() -> new ConflictException("El técnico indicado no existe."));
        AmbitoAreas.verificar(areas, () -> AmbitoAreas.dePersona(tecnico));
        if (!Boolean.TRUE.equals(tecnico.getActivo())) {
            throw new InvalidRequestException("El técnico asignado debe estar activo.");
        }
        return tecnico;
    }

    private void registrarEstado(Intervencion intervencion, EstadoIntervencion anterior, EstadoIntervencion nuevo,
                                 Usuario responsable, Instant fecha) {
        HistorialEstadoIntervencion registro = new HistorialEstadoIntervencion();
        registro.setIntervencion(intervencion);
        registro.setEstadoAnterior(anterior == null ? null : anterior.name());
        registro.setEstadoNuevo(nuevo.name());
        registro.setResponsable(responsable);
        registro.setCambiadoEn(fecha);
        historial.save(registro);
    }

    private void verificarAreas(Intervencion entidad, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var maquina = entidad.getMaquina();
            var lineaMaquina = maquina == null ? null : maquina.getLinea();
            var areaLineaMaquina = lineaMaquina == null ? null : lineaMaquina.getArea();
            var solicitud = entidad.getSolicitud();
            var maquinaSolicitud = solicitud == null ? null : solicitud.getMaquina();
            var lineaMaquinaSolicitud = maquinaSolicitud == null ? null : maquinaSolicitud.getLinea();
            var areaLineaMaquinaSolicitud = lineaMaquinaSolicitud == null ? null : lineaMaquinaSolicitud.getArea();
            var paradaSolicitud = solicitud == null ? null : solicitud.getParada();
            var lineaParadaSolicitud = paradaSolicitud == null ? null : paradaSolicitud.getLinea();
            var areaLineaParadaSolicitud = lineaParadaSolicitud == null ? null : lineaParadaSolicitud.getArea();
            var maquinaParadaSolicitud = paradaSolicitud == null ? null : paradaSolicitud.getMaquina();
            var lineaMaquinaParadaSolicitud = maquinaParadaSolicitud == null ? null : maquinaParadaSolicitud.getLinea();
            var areaLineaMaquinaParadaSolicitud = lineaMaquinaParadaSolicitud == null
                    ? null : lineaMaquinaParadaSolicitud.getArea();
            var ordenParadaSolicitud = paradaSolicitud == null ? null : paradaSolicitud.getOrden();
            var areaOrdenParadaSolicitud = ordenParadaSolicitud == null ? null : ordenParadaSolicitud.getArea();
            var lineaOrdenParadaSolicitud = ordenParadaSolicitud == null ? null : ordenParadaSolicitud.getLinea();
            var areaLineaOrdenParadaSolicitud = lineaOrdenParadaSolicitud == null
                    ? null : lineaOrdenParadaSolicitud.getArea();
            var areasEncontradas = new ArrayList<>(AmbitoAreas.dePersona(entidad.getTecnico()));
            areasEncontradas.addAll(AmbitoAreas.presentes(
                    entidades.id(areaLineaMaquina),
                    entidades.id(areaLineaMaquinaSolicitud),
                    entidades.id(areaLineaParadaSolicitud),
                    entidades.id(areaLineaMaquinaParadaSolicitud),
                    entidades.id(areaOrdenParadaSolicitud),
                    entidades.id(areaLineaOrdenParadaSolicitud)));
            return areasEncontradas;
        });
    }

    private void applyRequest(IntervencionRequestDto request, Intervencion entity) {
        entity.setMaquina(entidades.referencia(Maquina.class, request.maquinaId()));
        entity.setSolicitud(entidades.referencia(SolicitudMantenimiento.class, request.solicitudId()));
        entity.setTecnico(entidades.referencia(Persona.class, request.tecnicoId()));
        entity.setPrioridad(request.prioridad());
        entity.setFechaObjetivo(request.fechaObjetivo());
        entity.setDiagnostico(request.diagnostico());
        entity.setActividades(request.actividades());
        entity.setResultado(request.resultado());
        entity.setVerificacion(request.verificacion());
        entity.setEstado(request.estado());
        entity.setInicioIndisponibilidad(request.inicioIndisponibilidad());
        entity.setFinIndisponibilidad(request.finIndisponibilidad());
        entity.setVentanaConfirmada(request.ventanaConfirmada());
    }

    private IntervencionResponseDto toResponse(Intervencion entity) {
        return new IntervencionResponseDto(
            entity.getId(),
            entidades.id(entity.getMaquina()),
            entidades.id(entity.getSolicitud()),
            entidades.id(entity.getTecnico()),
            entity.getPrioridad(),
            entity.getFechaObjetivo(),
            entity.getDiagnostico(),
            entity.getActividades(),
            entity.getResultado(),
            entity.getVerificacion(),
            entity.getEstado(),
            entity.getInicioIndisponibilidad(),
            entity.getFinIndisponibilidad(),
            entity.getVentanaConfirmada()
        );
    }
}
