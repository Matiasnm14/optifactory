package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.RecepcionRequestDto;
import edu.upb.optifacotry.repository.dto.response.RecepcionResponseDto;
import edu.upb.optifacotry.repository.entity.Area;
import edu.upb.optifacotry.repository.entity.Proveedor;
import edu.upb.optifacotry.repository.entity.Recepcion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.RecepcionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class RecepcionService {
    private final RecepcionRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public RecepcionService(RecepcionRepository repository, PermisosService permisos, EntidadesJpa entidades) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<RecepcionResponseDto> findAll(Pageable pageable) {
        var areas = permisos.actorActual().areas();
        if (areas.isEmpty()) return Page.empty(pageable);
        return repository.findAll((r, q, c) -> r.get("area").get("id").in(areas), pageable)
                .map(this::respuesta);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public RecepcionResponseDto findById(UUID id) {
        return respuesta(buscar(id));
    }

    Recepcion buscar(UUID id) {
        var areas = permisos.actorActual().areas();
        Specification<Recepcion> visible = (r, q, c) -> areas.isEmpty() ? c.disjunction()
                : c.and(c.equal(r.get("id"), id), r.get("area").get("id").in(areas));
        return repository.findOne(visible).orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public RecepcionResponseDto create(RecepcionRequestDto request) {
        var actor = permisos.actorActual();
        if (request.proveedorId() == null || request.areaId() == null) {
            throw new InvalidRequestException("La recepción requiere proveedor y área.");
        }
        if (!actor.areas().contains(request.areaId())) throw new ResourceNotFoundException(request.areaId());
        var proveedor = entidades.bloquear(Proveedor.class, request.proveedorId());
        if (!Boolean.TRUE.equals(proveedor.getActivo())) throw new ConflictException("El proveedor está inactivo.");
        var recepcion = new Recepcion();
        recepcion.setProveedor(proveedor);
        recepcion.setArea(entidades.referencia(Area.class, request.areaId()));
        recepcion.setReferenciaCompra(texto(request.referenciaCompra()));
        recepcion.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        recepcion.setRecibidaEn(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        return respuesta(repository.saveAndFlush(recepcion));
    }

    static String texto(String valor) {
        if (valor == null || valor.isBlank()) return null;
        if (valor.indexOf(0) >= 0) throw new InvalidRequestException("El texto contiene un carácter inválido.");
        return valor.strip();
    }

    private RecepcionResponseDto respuesta(Recepcion recepcion) {
        return new RecepcionResponseDto(recepcion.getId(), entidades.id(recepcion.getProveedor()),
                recepcion.getReferenciaCompra(), entidades.id(recepcion.getResponsable()), recepcion.getRecibidaEn(),
                entidades.id(recepcion.getArea()));
    }

    @PreAuthorize("denyAll()")
    public RecepcionResponseDto update(UUID id, RecepcionRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }
}
