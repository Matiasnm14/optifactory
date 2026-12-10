package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.VersionProductoRequestDto;
import edu.upb.optifacotry.repository.dto.response.VersionProductoResponseDto;
import edu.upb.optifacotry.repository.entity.Producto;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.VersionProducto;
import edu.upb.optifacotry.repository.repos.OperacionProductoRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.VersionProductoRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class VersionProductoService {

    private final VersionProductoRepository repository;
    private final OrdenProduccionRepository ordenes;
    private final OperacionProductoRepository operaciones;
    private final EntidadesJpa entidades;
    private final AuditoriaCambioService auditoria;

    public VersionProductoService(VersionProductoRepository repository, OrdenProduccionRepository ordenes,
                                  OperacionProductoRepository operaciones, EntidadesJpa entidades,
                                  AuditoriaCambioService auditoria) {
        this.repository = repository;
        this.ordenes = ordenes;
        this.operaciones = operaciones;
        this.entidades = entidades;
        this.auditoria = auditoria;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'CALIDAD', 'INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<VersionProductoResponseDto> findAll(Pageable pageable) {
        return repository.findAll(pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'CALIDAD', 'INVENTARIO')")
    @Transactional(readOnly = true)
    public VersionProductoResponseDto findById(UUID id) {
        return repository.findById(id).map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public VersionProductoResponseDto create(VersionProductoRequestDto request) {
        VersionProducto entidad = new VersionProducto();
        applyRequest(request, entidad);
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        var respuesta = toResponse(guardada);
        auditoria.auditarCambioDeCatalogo("versiones_producto", respuesta.id(), "CREAR", null, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public VersionProductoResponseDto update(UUID id, VersionProductoRequestDto request) {
        VersionProducto entidad = entidades.bloquear(VersionProducto.class, id);
        var anterior = toResponse(entidad);
        if (!Objects.equals(anterior.productoId(), request.productoId())
                && (ordenes.existsByVersion_Id(id) || operaciones.existsByVersion_Id(id))) {
            throw new ConflictException("No se puede cambiar el producto de una versión con órdenes u operaciones asociadas.");
        }
        applyRequest(request, entidad);
        repository.flush();
        entidades.refrescar(entidad);
        var respuesta = toResponse(entidad);
        auditoria.auditarCambioDeCatalogo("versiones_producto", id, "ACTUALIZAR", anterior, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public void delete(UUID id) {
        VersionProducto entidad = entidades.bloquear(VersionProducto.class, id);
        var anterior = toResponse(entidad);
        repository.delete(entidad);
        repository.flush();
        auditoria.auditarCambioDeCatalogo("versiones_producto", id, "ELIMINAR", anterior, null);
    }

    private void applyRequest(VersionProductoRequestDto request, VersionProducto entity) {
        entity.setProducto(entidades.referencia(Producto.class, request.productoId()));
        entity.setVersion(request.version());
        entity.setCreadoPor(entidades.referencia(Usuario.class, request.creadoPor()));
        entity.setCreadoEn(request.creadoEn());
    }

    private VersionProductoResponseDto toResponse(VersionProducto entity) {
        return new VersionProductoResponseDto(
            entity.getId(),
            entidades.id(entity.getProducto()),
            entity.getVersion(),
            entidades.id(entity.getCreadoPor()),
            entity.getCreadoEn()
        );
    }
}
