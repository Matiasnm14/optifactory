package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ProductoRequestDto;
import edu.upb.optifacotry.repository.dto.response.ProductoResponseDto;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.Producto;
import edu.upb.optifacotry.repository.repos.ProductoRepository;
import edu.upb.optifacotry.repository.repos.RegistroProduccionRepository;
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
public class ProductoService {

    private final ProductoRepository repository;
    private final RegistroProduccionRepository registros;
    private final EntidadesJpa entidades;
    private final AuditoriaCambioService auditoria;

    public ProductoService(ProductoRepository repository, RegistroProduccionRepository registros,
                           EntidadesJpa entidades, AuditoriaCambioService auditoria) {
        this.repository = repository;
        this.registros = registros;
        this.entidades = entidades;
        this.auditoria = auditoria;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'CALIDAD', 'INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<ProductoResponseDto> findAll(Pageable pageable) {
        return repository.findAll(pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'CALIDAD', 'INVENTARIO')")
    @Transactional(readOnly = true)
    public ProductoResponseDto findById(UUID id) {
        return repository.findById(id).map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public ProductoResponseDto create(ProductoRequestDto request) {
        Producto entidad = new Producto();
        applyRequest(request, entidad);
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        var respuesta = toResponse(guardada);
        auditoria.auditarCambioDeCatalogo("productos", respuesta.id(), "CREAR", null, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public ProductoResponseDto update(UUID id, ProductoRequestDto request) {
        Producto entidad = entidades.bloquear(Producto.class, id);
        var anterior = toResponse(entidad);
        if (!Objects.equals(anterior.unidad(), request.unidad())
                && registros.existsByOperacionOrden_Orden_Version_Producto_Id(id)) {
            throw new ConflictException("No se puede cambiar la unidad de un producto con avances de producción.");
        }
        applyRequest(request, entidad);
        repository.flush();
        entidades.refrescar(entidad);
        var respuesta = toResponse(entidad);
        auditoria.auditarCambioDeCatalogo("productos", id, "ACTUALIZAR", anterior, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public void delete(UUID id) {
        Producto entidad = entidades.bloquear(Producto.class, id);
        var anterior = toResponse(entidad);
        repository.delete(entidad);
        repository.flush();
        auditoria.auditarCambioDeCatalogo("productos", id, "ELIMINAR", anterior, null);
    }

    private void applyRequest(ProductoRequestDto request, Producto entity) {
        entity.setCodigo(request.codigo());
        entity.setNombre(request.nombre());
        entity.setUnidad(request.unidad());
        entity.setArticulo(entidades.referencia(Articulo.class, request.articuloId()));
        entity.setActivo(request.activo());
    }

    private ProductoResponseDto toResponse(Producto entity) {
        return new ProductoResponseDto(
            entity.getId(),
            entity.getCodigo(),
            entity.getNombre(),
            entity.getUnidad(),
            entidades.id(entity.getArticulo()),
            entity.getActivo()
        );
    }
}
