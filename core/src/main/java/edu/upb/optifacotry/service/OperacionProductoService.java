package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.OperacionProductoRequestDto;
import edu.upb.optifacotry.repository.dto.response.OperacionProductoResponseDto;
import edu.upb.optifacotry.repository.entity.OperacionProducto;
import edu.upb.optifacotry.repository.entity.VersionProducto;
import edu.upb.optifacotry.repository.repos.OperacionOrdenRepository;
import edu.upb.optifacotry.repository.repos.OperacionProductoRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class OperacionProductoService {

    private final OperacionProductoRepository repository;
    private final OperacionOrdenRepository operacionesOrden;
    private final EntidadesJpa entidades;
    private final AuditoriaCambioService auditoria;

    public OperacionProductoService(OperacionProductoRepository repository, OperacionOrdenRepository operacionesOrden,
                                EntidadesJpa entidades,
                                AuditoriaCambioService auditoria) {
        this.repository = repository;
        this.operacionesOrden = operacionesOrden;
        this.entidades = entidades;
        this.auditoria = auditoria;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'CALIDAD', 'INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<OperacionProductoResponseDto> findAll(UUID versionId, Pageable pageable) {
        if (versionId == null) {
            return repository.findAll(pageable).map(this::toResponse);
        }

        Pageable porSecuencia = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by("secuencia", "id"));
        return repository.findByVersion_Id(versionId, porSecuencia).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'CALIDAD', 'INVENTARIO')")
    @Transactional(readOnly = true)
    public OperacionProductoResponseDto findById(UUID id) {
        return repository.findById(id).map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public OperacionProductoResponseDto create(OperacionProductoRequestDto request) {
        OperacionProducto entidad = new OperacionProducto();
        applyRequest(request, entidad);
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        var respuesta = toResponse(guardada);
        auditoria.auditarCambioDeCatalogo("operaciones_producto", respuesta.id(), "CREAR", null, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public OperacionProductoResponseDto update(UUID id, OperacionProductoRequestDto request) {
        OperacionProducto entidad = entidades.bloquear(OperacionProducto.class, id);
        var anterior = toResponse(entidad);
        if (!request.versionId().equals(anterior.versionId()) && operacionesOrden.existsByOperacionProducto_Id(id)) {
            throw new ConflictException("No se puede cambiar la versión de una operación de producto asignada a una orden.");
        }
        applyRequest(request, entidad);
        repository.flush();
        entidades.refrescar(entidad);
        var respuesta = toResponse(entidad);
        auditoria.auditarCambioDeCatalogo("operaciones_producto", id, "ACTUALIZAR", anterior, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public void delete(UUID id) {
        OperacionProducto entidad = entidades.bloquear(OperacionProducto.class, id);
        var anterior = toResponse(entidad);
        repository.delete(entidad);
        repository.flush();
        auditoria.auditarCambioDeCatalogo("operaciones_producto", id, "ELIMINAR", anterior, null);
    }

    private void applyRequest(OperacionProductoRequestDto request, OperacionProducto entity) {
        if (!request.versionId().equals(entidades.id(entity.getVersion()))) {
            entity.setVersion(entidades.bloquear(VersionProducto.class, request.versionId()));
        }
        entity.setNombre(request.nombre());
        entity.setSecuencia(request.secuencia());
    }

    private OperacionProductoResponseDto toResponse(OperacionProducto entity) {
        return new OperacionProductoResponseDto(
            entity.getId(),
            entidades.id(entity.getVersion()),
            entity.getNombre(),
            entity.getSecuencia()
        );
    }
}
