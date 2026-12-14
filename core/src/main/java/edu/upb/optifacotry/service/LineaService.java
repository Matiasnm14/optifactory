package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.LineaRequestDto;
import edu.upb.optifacotry.repository.dto.response.LineaResponseDto;
import edu.upb.optifacotry.repository.entity.Area;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.ParadaRepository;
import edu.upb.optifacotry.repository.repos.RegistroProduccionRepository;
import edu.upb.optifacotry.repository.repos.ReporteAvanceOrdenRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class LineaService {

    private final LineaRepository repository;
    private final OrdenProduccionRepository ordenes;
    private final RegistroProduccionRepository registros;
    private final ReporteAvanceOrdenRepository reportes;
    private final ParadaRepository paradas;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final AuditoriaCambioService auditoria;
    private final JsonMapper json;
    private final CoberturaOrdenesVigentes cobertura;

    public LineaService(LineaRepository repository, OrdenProduccionRepository ordenes,
                         RegistroProduccionRepository registros, ReporteAvanceOrdenRepository reportes,
                         ParadaRepository paradas, PermisosService permisos,
                         EntidadesJpa entidades, AuditoriaCambioService auditoria, JsonMapper json,
                         CoberturaOrdenesVigentes cobertura) {
        this.repository = repository;
        this.ordenes = ordenes;
        this.registros = registros;
        this.reportes = reportes;
        this.paradas = paradas;
        this.permisos = permisos;
        this.entidades = entidades;
        this.auditoria = auditoria;
        this.json = json;
        this.cobertura = cobertura;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO', 'PERSONAL', 'CALIDAD')")
    @Transactional(readOnly = true)
    public Page<LineaResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                LineaRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO', 'PERSONAL', 'CALIDAD')")
    @Transactional(readOnly = true)
    public LineaResponseDto findById(UUID id) {
        var filtro = LineaRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public LineaResponseDto create(LineaRequestDto request) {
        var actor = permisos.actorActual();
        Linea entidad = new Linea();
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        var respuesta = toResponse(guardada);
        auditoria.agregarAuditoria("lineas", guardada.getId(), "CREAR", null,
                json.valueToTree(respuesta), null, entidades.referencia(Usuario.class, actor.usuarioId()));
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('RESPONSABLE_MANTENIMIENTO')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LineaResponseDto update(UUID id, LineaRequestDto request) {
        var actor = permisos.actorActual();
        Linea entidad = entidades.bloquear(Linea.class, id);
        verificarAreas(entidad, actor.areas());
        var anterior = toResponse(entidad);
        UUID areaSolicitada = request.areaId();
        AmbitoAreas.verificar(actor.areas(), () -> AmbitoAreas.presentes(areaSolicitada));
        if (!anterior.areaId().equals(areaSolicitada)
                && (ordenes.existsByLinea_Id(id) || registros.existsByLinea_Id(id) || reportes.existsByLineaId(id))) {
            throw new ConflictException("No se puede cambiar el área de una línea con órdenes o avances registrados.");
        }
        if (!anterior.areaId().equals(areaSolicitada)
                && (paradas.existsByLinea_Id(id) || paradas.existsByLineaIsNullAndMaquina_Linea_Id(id))) {
            throw new ConflictException("No se puede cambiar el área de una línea con paradas registradas.");
        }
        var asignaciones = Boolean.TRUE.equals(anterior.activo()) && Boolean.FALSE.equals(request.activo())
                ? cobertura.enLinea(entidad) : List.<CoberturaOrdenesVigentes.Asignacion>of();
        applyRequest(request, entidad);
        repository.flush();
        cobertura.verificar(asignaciones);
        entidades.refrescar(entidad);
        var respuesta = toResponse(entidad);
        auditoria.agregarAuditoria("lineas", id, "ACTUALIZAR", json.valueToTree(anterior),
                json.valueToTree(respuesta), null, entidades.referencia(Usuario.class, actor.usuarioId()));
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public void delete(UUID id) {
        var actor = permisos.actorActual();
        Linea entidad = entidades.bloquear(Linea.class, id);
        verificarAreas(entidad, actor.areas());
        var anterior = toResponse(entidad);
        repository.delete(entidad);
        repository.flush();
        auditoria.agregarAuditoria("lineas", id, "ELIMINAR", json.valueToTree(anterior),
                null, null, entidades.referencia(Usuario.class, actor.usuarioId()));
    }

    private void verificarAreas(Linea entidad, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var area = entidad.getArea();
            return AmbitoAreas.presentes(entidades.id(area));
        });
    }

    private void applyRequest(LineaRequestDto request, Linea entity) {
        entity.setArea(entidades.referencia(Area.class, request.areaId()));
        entity.setNombre(request.nombre());
        entity.setUbicacion(request.ubicacion());
        entity.setCapacidad(request.capacidad());
        entity.setUnidadCapacidad(request.unidadCapacidad());
        entity.setPeriodoCapacidad(request.periodoCapacidad());
        if (request.dotacionMinima() != null) {
            entity.setDotacionMinima(request.dotacionMinima());
        }
        if (request.activo() != null) {
            entity.setActivo(request.activo());
        }
    }

    private LineaResponseDto toResponse(Linea entity) {
        return new LineaResponseDto(
            entity.getId(),
            entidades.id(entity.getArea()),
            entity.getNombre(),
            entity.getUbicacion(),
            entity.getCapacidad(),
            entity.getUnidadCapacidad(),
            entity.getPeriodoCapacidad(),
            entity.getDotacionMinima(),
            entity.getActivo()
        );
    }
}
