package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.OperacionOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.response.OperacionOrdenResponseDto;
import edu.upb.optifacotry.repository.entity.DecisionLote;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OperacionProducto;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.repos.DisposicionLoteRepository;
import edu.upb.optifacotry.repository.repos.LoteRepository;
import edu.upb.optifacotry.repository.repos.OperacionOrdenRepository;
import edu.upb.optifacotry.repository.repos.RegistroProduccionRepository;
import edu.upb.optifacotry.repository.repos.ReporteAvanceOrdenRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class OperacionOrdenService {

    private final OperacionOrdenRepository repository;
    private final RegistroProduccionRepository registros;
    private final ReporteAvanceOrdenRepository reportes;
    private final DisposicionLoteRepository disposiciones;
    private final LoteRepository lotes;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public OperacionOrdenService(OperacionOrdenRepository repository,
                                 RegistroProduccionRepository registros,
                                 ReporteAvanceOrdenRepository reportes,
                                 DisposicionLoteRepository disposiciones,
                                 LoteRepository lotes,
                                 PermisosService permisos,
                                 EntidadesJpa entidades) {
        this.repository = repository;
        this.registros = registros;
        this.reportes = reportes;
        this.disposiciones = disposiciones;
        this.lotes = lotes;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<OperacionOrdenResponseDto> findAll(UUID ordenId, Pageable pageable) {
        var filtro = OperacionOrdenRepository.visibles(permisos.actorActual().areas());
        if (ordenId != null) {
            filtro = filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("orden").get("id"), ordenId));
        }
        return repository.findAll(filtro, pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public OperacionOrdenResponseDto findById(UUID id) {
        var filtro = OperacionOrdenRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public OperacionOrdenResponseDto create(OperacionOrdenRequestDto request) {
        var actor = permisos.actorActual();
        OperacionOrden entidad = new OperacionOrden();
        applyRequest(request, entidad, actor.areas());
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public OperacionOrdenResponseDto update(UUID id, OperacionOrdenRequestDto request) {
        var actor = permisos.actorActual();
        OperacionOrden entidad = entidades.bloquear(OperacionOrden.class, id);
        verificarAreas(entidad, actor.areas());
        boolean cambiaOrden = !Objects.equals(entidades.id(entidad.getOrden()), request.ordenId());
        boolean cambiaOperacion = !Objects.equals(entidades.id(entidad.getOperacionProducto()), request.operacionProductoId());
        if ((cambiaOrden || cambiaOperacion)
                && disposiciones.existsByOperacionOrden_IdAndDecision(id, DecisionLote.REPROCESO.name())) {
            throw new ConflictException("La autorización de reproceso fija la orden y la operación del producto.");
        }
        if ((cambiaOrden || cambiaOperacion) && lotes.existeHistorialDeOperacionOrigen(id)) {
            throw new ConflictException("Los lotes de origen con historial fijan la orden y la operación del producto.");
        }
        if ((cambiaOrden || cambiaOperacion)
                && (registros.existsByOperacionOrden_Id(id) || reportes.existsByOperacionOrdenId(id))) {
            throw new ConflictException("No se puede cambiar la orden ni la operación del producto cuando existen avances registrados.");
        }
        applyRequest(request, entidad, actor.areas());
        repository.flush();
        entidades.refrescar(entidad);
        return toResponse(entidad);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public void delete(UUID id) {
        var actor = permisos.actorActual();
        OperacionOrden entidad = entidades.bloquear(OperacionOrden.class, id);
        verificarAreas(entidad, actor.areas());
        repository.delete(entidad);
        repository.flush();
    }

    private void verificarAreas(OperacionOrden entidad, Set<UUID> areas) {
        verificarAreaOrden(entidad.getOrden(), areas);
    }

    private void verificarAreaOrden(OrdenProduccion orden, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var lineaOrden = orden == null ? null : orden.getLinea();
            var areaLineaOrden = lineaOrden == null ? null : lineaOrden.getArea();
            return AmbitoAreas.presentes(entidades.id(areaLineaOrden));
        });
    }

    private void applyRequest(OperacionOrdenRequestDto request, OperacionOrden entity, Set<UUID> areas) {
        var orden = request.ordenId() == null ? null : entidades.bloquear(OrdenProduccion.class, request.ordenId());
        verificarAreaOrden(orden, areas);
        var operacion = request.operacionProductoId() == null ? null
                : entidades.bloquear(OperacionProducto.class, request.operacionProductoId());
        if (operacion != null) {
            UUID versionId = entidades.id(orden.getVersion());
            if (versionId == null || !versionId.equals(entidades.id(operacion.getVersion()))) {
                throw new InvalidRequestException("La operación del producto debe pertenecer a la versión de la orden.");
            }
        }
        entity.setOrden(orden);
        entity.setOperacionProducto(operacion);
        entity.setSecuencia(request.secuencia());
        entity.setEstado(request.estado());
    }

    private OperacionOrdenResponseDto toResponse(OperacionOrden entity) {
        return new OperacionOrdenResponseDto(
            entity.getId(),
            entidades.id(entity.getOrden()),
            entidades.id(entity.getOperacionProducto()),
            entity.getSecuencia(),
            entity.getEstado()
        );
    }
}
