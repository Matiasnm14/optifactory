package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ArticuloRequestDto;
import edu.upb.optifacotry.repository.dto.response.ArticuloResponseDto;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.repos.ArticuloRepository;
import edu.upb.optifacotry.repository.repos.DetalleRecepcionRepository;
import edu.upb.optifacotry.repository.repos.MovimientoInventarioRepository;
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
public class ArticuloService {

    private final ArticuloRepository repository;
    private final EntidadesJpa entidades;
    private final AuditoriaCambioService auditoria;
    private final MovimientoInventarioRepository movimientos;
    private final DetalleRecepcionRepository detallesRecepcion;

    public ArticuloService(ArticuloRepository repository, EntidadesJpa entidades,
                           AuditoriaCambioService auditoria, MovimientoInventarioRepository movimientos,
                           DetalleRecepcionRepository detallesRecepcion) {
        this.repository = repository;
        this.entidades = entidades;
        this.auditoria = auditoria;
        this.movimientos = movimientos;
        this.detallesRecepcion = detallesRecepcion;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<ArticuloResponseDto> findAll(Pageable pageable) {
        return repository.findAll(pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public ArticuloResponseDto findById(UUID id) {
        return repository.findById(id).map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public ArticuloResponseDto create(ArticuloRequestDto request) {
        Articulo entidad = new Articulo();
        applyRequest(request, entidad);
        if (entidad.getActivo() == null) {
            entidad.setActivo(true);
        }
        if (entidad.getRequiereLote() == null) {
            entidad.setRequiereLote(false);
        }
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        var respuesta = toResponse(guardada);
        auditoria.auditarCambioDeCatalogo("articulos", respuesta.id(), "CREAR", null, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public ArticuloResponseDto update(UUID id, ArticuloRequestDto request) {
        Articulo entidad = entidades.bloquear(Articulo.class, id);
        boolean cambiaUnidad = !Objects.equals(entidad.getUnidad(), request.unidad());
        boolean cambiaLote = request.requiereLote() != null
                && Boolean.TRUE.equals(entidad.getRequiereLote()) != request.requiereLote();
        if ((cambiaUnidad || cambiaLote) && (movimientos.existsByArticulo_Id(id) || detallesRecepcion.existsByArticulo_Id(id))) {
            throw new ConflictException("No se puede cambiar la unidad o el uso de lotes de un artículo con recepciones o movimientos registrados.");
        }
        var anterior = toResponse(entidad);
        applyRequest(request, entidad);
        repository.flush();
        entidades.refrescar(entidad);
        var respuesta = toResponse(entidad);
        auditoria.auditarCambioDeCatalogo("articulos", id, "ACTUALIZAR", anterior, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public void delete(UUID id) {
        Articulo entidad = entidades.bloquear(Articulo.class, id);
        var anterior = toResponse(entidad);
        repository.delete(entidad);
        repository.flush();
        auditoria.auditarCambioDeCatalogo("articulos", id, "ELIMINAR", anterior, null);
    }

    private void applyRequest(ArticuloRequestDto request, Articulo entity) {
        entity.setCodigo(request.codigo());
        entity.setNombre(request.nombre());
        entity.setCategoria(request.categoria());
        entity.setUnidad(request.unidad());
        if (request.requiereLote() != null) {
            entity.setRequiereLote(request.requiereLote());
        }
        if (request.activo() != null) {
            entity.setActivo(request.activo());
        }
    }

    private ArticuloResponseDto toResponse(Articulo entity) {
        return new ArticuloResponseDto(
            entity.getId(),
            entity.getCodigo(),
            entity.getNombre(),
            entity.getCategoria(),
            entity.getUnidad(),
            entity.getRequiereLote(),
            entity.getActivo()
        );
    }
}
