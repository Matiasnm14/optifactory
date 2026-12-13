package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.RecursoCompatibleRequestDto;
import edu.upb.optifacotry.repository.dto.request.RecursoCompatibleUpdateDto;
import edu.upb.optifacotry.repository.dto.response.RecursoCompatibleResponseDto;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.OperacionProducto;
import edu.upb.optifacotry.repository.entity.RecursoCompatible;
import edu.upb.optifacotry.repository.repos.RecursoCompatibleRepository;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class RecursoCompatibleService {

    private final RecursoCompatibleRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final AuditoriaCambioService auditoria;
    private final CoberturaOrdenesVigentes cobertura;

    public RecursoCompatibleService(RecursoCompatibleRepository repository,
                                    PermisosService permisos,
                                    EntidadesJpa entidades,
                                    AuditoriaCambioService auditoria, CoberturaOrdenesVigentes cobertura) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.auditoria = auditoria;
        this.cobertura = cobertura;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<RecursoCompatibleResponseDto> findAll(UUID operacionId, Pageable pageable) {
        var filtro = RecursoCompatibleRepository.visibles(permisos.actorActual().areas());
        if (operacionId != null) {
            filtro = filtro.and(RecursoCompatibleRepository.deOperacion(operacionId));
        }
        return repository.findAll(filtro, pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public RecursoCompatibleResponseDto findById(UUID id) {
        var filtro = RecursoCompatibleRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public RecursoCompatibleResponseDto create(RecursoCompatibleRequestDto request) {
        var actor = permisos.actorActual();
        RecursoCompatible entidad = new RecursoCompatible();
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        bloquearOperaciones(request.operacionId());
        bloquearAsignaciones(null, null, request.lineaId(), request.maquinaId());
        verificarAreas(entidad, actorVigente().areas());
        validarDestino(entidad);
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        var respuesta = toResponse(guardada);
        auditoria.auditarCambioDeCatalogo("recursos_compatibles", respuesta.id(), "CREAR", null, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RecursoCompatibleResponseDto update(UUID id, RecursoCompatibleUpdateDto request) {
        var actor = permisos.actorActual();
        var entidad = bloquearRecursoYOperaciones(id, request.operacionId(), actor.areas());
        var anterior = toResponse(entidad);
        UUID operacionId = request.operacionId() == null ? anterior.operacionId() : request.operacionId();
        boolean reasigna = !Objects.equals(anterior.operacionId(), operacionId)
                || !Objects.equals(anterior.lineaId(), request.lineaId())
                || !Objects.equals(anterior.maquinaId(), request.maquinaId());
        List<CoberturaOrdenesVigentes.Asignacion> asignaciones = List.of();
        if (reasigna) {
            if (request.lineaId() != null || request.maquinaId() != null) {
                verificarAreas(entidades.referencia(Linea.class, request.lineaId()),
                        entidades.referencia(Maquina.class, request.maquinaId()), actor.areas());
            }
            bloquearAsignaciones(anterior.lineaId(), anterior.maquinaId(), request.lineaId(), request.maquinaId());
            actor = actorVigente();
            verificarAreas(entidad, actor.areas());
            asignaciones = coberturaVigente(entidad);
        }
        applyRequest(new RecursoCompatibleRequestDto(operacionId, request.lineaId(), request.maquinaId(),
                request.capacidadCantidad(), request.capacidadUnidad(), request.capacidadPeriodoSegundos()), entidad);
        verificarAreas(entidad, actor.areas());
        if (reasigna) validarDestino(entidad);
        repository.flush();
        cobertura.verificar(asignaciones);
        entidades.refrescar(entidad);
        var respuesta = toResponse(entidad);
        auditoria.auditarCambioDeCatalogo("recursos_compatibles", id, "ACTUALIZAR", anterior, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(UUID id) {
        var entidad = bloquearRecursoYOperaciones(id, null, permisos.actorActual().areas());
        var anterior = toResponse(entidad);
        bloquearAsignaciones(anterior.lineaId(), anterior.maquinaId(), null, null);
        verificarAreas(entidad, actorVigente().areas());
        var asignaciones = coberturaVigente(entidad);
        repository.delete(entidad);
        repository.flush();
        cobertura.verificar(asignaciones);
        auditoria.auditarCambioDeCatalogo("recursos_compatibles", id, "ELIMINAR", anterior, null);
    }

    private RecursoCompatible bloquearRecursoYOperaciones(UUID id, UUID destino, Set<UUID> areas) {
        var recurso = repository.findById(id).orElseThrow(() -> new ResourceNotFoundException(id));
        verificarAreas(recurso, areas);
        UUID operacionAnterior = entidades.id(recurso.getOperacion());
        bloquearOperaciones(operacionAnterior, destino);

        var bloqueado = entidades.bloquear(RecursoCompatible.class, id);
        entidades.refrescar(bloqueado);
        if (!Objects.equals(operacionAnterior, entidades.id(bloqueado.getOperacion()))) {
            throw new ConflictException("La operación del recurso cambió. Consultá el recurso y volvé a intentar.");
        }
        verificarAreas(bloqueado, areas);
        return bloqueado;
    }

    private void bloquearOperaciones(UUID... ids) {
        // El catálogo bloquea primero la operación y después las líneas afectadas.
        for (UUID id : new TreeSet<>(AmbitoAreas.presentes(ids))) {
            try {
                entidades.bloquear(OperacionProducto.class, id);
            } catch (ResourceNotFoundException exception) {
                throw new ConflictException("La operación requiere una referencia existente.");
            }
        }
    }

    private PermisosService.Actor actorVigente() {
        var actor = permisos.actorActualParaEscritura();
        if (!actor.roles().contains("SUPERVISION_PRODUCCION")) {
            throw new ForbiddenOperationException("Se requiere el rol vigente de Supervisión de Producción.");
        }
        return actor;
    }

    private List<CoberturaOrdenesVigentes.Asignacion> coberturaVigente(RecursoCompatible recurso) {
        var linea = recurso.getLinea();
        var maquina = recurso.getMaquina();
        if (maquina != null) {
            if (!Boolean.TRUE.equals(maquina.getActivo()) || maquina.getLinea() == null
                    || (linea != null && !entidades.id(linea).equals(entidades.id(maquina.getLinea())))) {
                return List.of();
            }
            linea = maquina.getLinea();
        }
        UUID version = recurso.getOperacion() == null ? null : entidades.id(recurso.getOperacion().getVersion());
        return cobertura.deVersionEnLinea(linea, version);
    }

    private void verificarAreas(RecursoCompatible entidad, Set<UUID> areas) {
        verificarAreas(entidad.getLinea(), entidad.getMaquina(), areas);
    }

    private void verificarAreas(Linea linea, Maquina maquina, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var areaLinea = linea == null ? null : linea.getArea();
            var lineaMaquina = maquina == null ? null : maquina.getLinea();
            var areaLineaMaquina = lineaMaquina == null ? null : lineaMaquina.getArea();
            return AmbitoAreas.presentes(entidades.id(areaLinea), entidades.id(areaLineaMaquina));
        });
    }

    void applyRequest(RecursoCompatibleRequestDto request, RecursoCompatible entity) {
        if (request.lineaId() == null && request.maquinaId() == null) {
            throw new InvalidRequestException("Indica una línea o una máquina compatible.");
        }

        boolean sinCapacidad = request.capacidadCantidad() == null && request.capacidadUnidad() == null
                && request.capacidadPeriodoSegundos() == null;
        if (!sinCapacidad && (request.capacidadCantidad() == null || request.capacidadCantidad().signum() <= 0
                || request.capacidadUnidad() == null || request.capacidadUnidad().isBlank()
                || request.capacidadPeriodoSegundos() == null || request.capacidadPeriodoSegundos() <= 0)) {
            throw new InvalidRequestException("La capacidad requiere cantidad positiva, unidad y período positivo.");
        }
        entity.setOperacion(entidades.referencia(OperacionProducto.class, request.operacionId()));
        entity.setLinea(entidades.referencia(Linea.class, request.lineaId()));
        entity.setMaquina(entidades.referencia(Maquina.class, request.maquinaId()));
        entity.setCapacidadCantidad(request.capacidadCantidad());
        entity.setCapacidadUnidad(request.capacidadUnidad());
        entity.setCapacidadPeriodoSegundos(request.capacidadPeriodoSegundos());
    }

    private void bloquearAsignaciones(UUID lineaAnterior, UUID maquinaAnterior, UUID lineaNueva, UUID maquinaNueva) {
        var maquinas = new TreeSet<>(AmbitoAreas.presentes(maquinaAnterior, maquinaNueva));
        var afectadas = new TreeSet<>(AmbitoAreas.presentes(lineaAnterior, lineaNueva));
        try {
            for (UUID id : maquinas) {
                var maquina = entidades.bloquear(Maquina.class, id);
                entidades.refrescar(maquina);
                UUID linea = entidades.id(maquina.getLinea());
                if (linea != null) afectadas.add(linea);
            }
        } catch (ResourceNotFoundException exception) {
            throw new ConflictException("La operación requiere una referencia existente.");
        }
        cobertura.bloquearLineas(afectadas);
    }

    void validarDestino(RecursoCompatible recurso) {
        var maquina = recurso.getMaquina();
        if (maquina != null && !Boolean.TRUE.equals(maquina.getActivo())) {
            throw new ConflictException("La máquina debe estar activa para configurar la compatibilidad.");
        }
        var linea = recurso.getLinea();
        var lineaMaquina = maquina == null ? null : maquina.getLinea();
        if ((linea != null && !Boolean.TRUE.equals(linea.getActivo()))
                || (lineaMaquina != null && !Boolean.TRUE.equals(lineaMaquina.getActivo()))) {
            throw new ConflictException("La línea debe estar activa para configurar la compatibilidad.");
        }
    }

    private RecursoCompatibleResponseDto toResponse(RecursoCompatible entity) {
        return new RecursoCompatibleResponseDto(
            entity.getId(),
            entidades.id(entity.getOperacion()),
            entidades.id(entity.getLinea()),
            entidades.id(entity.getMaquina()),
            entity.getCapacidadCantidad(),
            entity.getCapacidadUnidad(),
            entity.getCapacidadPeriodoSegundos()
        );
    }
}
