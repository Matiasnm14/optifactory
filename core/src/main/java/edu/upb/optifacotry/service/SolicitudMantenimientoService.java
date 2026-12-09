package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.SolicitudMantenimientoRequestDto;
import edu.upb.optifacotry.repository.dto.response.SolicitudMantenimientoResponseDto;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.Parada;
import edu.upb.optifacotry.repository.entity.SolicitudMantenimiento;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.SolicitudMantenimientoRepository;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import edu.upb.optifacotry.repository.repos.ParadaRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Service
public class SolicitudMantenimientoService {

    private final SolicitudMantenimientoRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final MaquinaRepository maquinas;
    private final ParadaRepository paradas;
    private final AuditoriaCambioService auditoria;

    public SolicitudMantenimientoService(SolicitudMantenimientoRepository repository,
                                         PermisosService permisos,
                                         EntidadesJpa entidades, MaquinaRepository maquinas,
                                         ParadaRepository paradas, AuditoriaCambioService auditoria) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.maquinas = maquinas;
        this.paradas = paradas;
        this.auditoria = auditoria;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<SolicitudMantenimientoResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                SolicitudMantenimientoRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<SolicitudMantenimientoResponseDto> pendientes(Pageable pageable) {
        var actor = permisos.actorActual();
        return repository.findAll(SolicitudMantenimientoRepository.visibles(actor.areas())
                .and((r, q, c) -> c.equal(r.get("estado"), EstadoSolicitudMantenimiento.PENDIENTE.name())), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<SolicitudMantenimientoResponseDto> propias(Pageable pageable) {
        var actor = permisos.actorActual();
        return repository.findAll(SolicitudMantenimientoRepository.visibles(actor.areas())
                .and((r, q, c) -> c.equal(r.get("solicitante").get("id"), actor.usuarioId())), pageable)
                .map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public SolicitudMantenimientoResponseDto findById(UUID id) {
        var actor = permisos.actorActual();
        var filtro = SolicitudMantenimientoRepository.visibles(actor.areas());
        if (!actor.roles().contains("MANTENIMIENTO") && !actor.roles().contains("RESPONSABLE_MANTENIMIENTO")) {
            filtro = filtro.and((r, q, c) -> c.equal(r.get("solicitante").get("id"), actor.usuarioId()));
        }
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public SolicitudMantenimientoResponseDto create(SolicitudMantenimientoRequestDto request) {
        var actor = permisos.actorActual();
        validarDatos(request);
        SolicitudMantenimiento entidad = new SolicitudMantenimiento();
        Maquina maquina = maquinas.findById(request.maquinaId())
                .orElseThrow(() -> new ConflictException("La máquina indicada no existe."));
        Parada parada = request.paradaId() == null ? null : paradas.findById(request.paradaId())
                .orElseThrow(() -> new ConflictException("La parada indicada no existe."));
        entidad.setMaquina(maquina);
        entidad.setParada(parada);
        verificarAreas(entidad, actor.areas());
        AmbitoAreas.verificar(actor.areas(), () -> {
            var linea = maquina.getLinea();
            return AmbitoAreas.presentes(entidades.id(linea == null ? null : linea.getArea()));
        });
        if (parada != null && !request.maquinaId().equals(entidades.id(parada.getMaquina()))) {
            throw new InvalidRequestException("La parada debe pertenecer a la máquina de la solicitud.");
        }
        entidad.setDescripcion(request.descripcion().strip());
        entidad.setEstado(EstadoSolicitudMantenimiento.PENDIENTE.name());
        entidad.setSolicitante(entidades.referencia(Usuario.class, actor.usuarioId()));
        entidad.setCreadaEn(Instant.now());
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public SolicitudMantenimientoResponseDto atender(UUID id) {
        var actor = permisos.actorActual();
        SolicitudMantenimiento entidad = entidades.bloquear(SolicitudMantenimiento.class, id);
        verificarAreas(entidad, actor.areas());
        if (!EstadoSolicitudMantenimiento.PENDIENTE.name().equals(entidad.getEstado())) {
            throw new ConflictException("Solo una solicitud pendiente puede marcarse como atendida.");
        }
        var anterior = toResponse(entidad);
        entidad.setEstado(EstadoSolicitudMantenimiento.ATENDIDA.name());
        repository.flush();
        var resultado = toResponse(entidad);
        auditoria.auditarCambioDeCatalogo("solicitudes_mantenimiento", id, "ATENDER", anterior, resultado);
        return resultado;
    }

    private void validarDatos(SolicitudMantenimientoRequestDto request) {
        if (request.maquinaId() == null || request.descripcion() == null || request.descripcion().isBlank()) {
            throw new InvalidRequestException("La solicitud requiere máquina y descripción.");
        }
    }

    private void verificarAreas(SolicitudMantenimiento entidad, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var maquina = entidad.getMaquina();
            var lineaMaquina = maquina == null ? null : maquina.getLinea();
            var areaLineaMaquina = lineaMaquina == null ? null : lineaMaquina.getArea();
            var parada = entidad.getParada();
            var lineaParada = parada == null ? null : parada.getLinea();
            var areaLineaParada = lineaParada == null ? null : lineaParada.getArea();
            var maquinaParada = parada == null ? null : parada.getMaquina();
            var lineaMaquinaParada = maquinaParada == null ? null : maquinaParada.getLinea();
            var areaLineaMaquinaParada = lineaMaquinaParada == null ? null : lineaMaquinaParada.getArea();
            var ordenParada = parada == null ? null : parada.getOrden();
            var areaOrdenParada = ordenParada == null ? null : ordenParada.getArea();
            var lineaOrdenParada = ordenParada == null ? null : ordenParada.getLinea();
            var areaLineaOrdenParada = lineaOrdenParada == null ? null : lineaOrdenParada.getArea();
            return AmbitoAreas.presentes(
                    entidades.id(areaLineaMaquina),
                    entidades.id(areaLineaParada),
                    entidades.id(areaLineaMaquinaParada),
                    entidades.id(areaOrdenParada),
                    entidades.id(areaLineaOrdenParada));
        });
    }

    private SolicitudMantenimientoResponseDto toResponse(SolicitudMantenimiento entity) {
        return new SolicitudMantenimientoResponseDto(
            entity.getId(),
            entidades.id(entity.getMaquina()),
            entidades.id(entity.getParada()),
            entity.getDescripcion(),
            entity.getEstado(),
            entidades.id(entity.getSolicitante()),
            entity.getCreadaEn()
        );
    }
}
