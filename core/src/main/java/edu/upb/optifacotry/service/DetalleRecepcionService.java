package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.DetalleRecepcionRequestDto;
import edu.upb.optifacotry.repository.dto.response.DetalleRecepcionResponseDto;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.DetalleRecepcion;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.repos.DetalleRecepcionRepository;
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

import java.math.BigDecimal;
import java.util.UUID;

@Service
public class DetalleRecepcionService {
    private final DetalleRecepcionRepository repository;
    private final RecepcionService recepciones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public DetalleRecepcionService(DetalleRecepcionRepository repository, RecepcionService recepciones,
                                   PermisosService permisos, EntidadesJpa entidades) {
        this.repository = repository;
        this.recepciones = recepciones;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<DetalleRecepcionResponseDto> findAll(Pageable pageable) {
        return repository.findAll(visibles(), pageable).map(this::respuesta);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public DetalleRecepcionResponseDto findById(UUID id) {
        return respuesta(buscar(id));
    }

    private Specification<DetalleRecepcion> visibles() {
        var areas = permisos.actorActual().areas();
        return (r, q, c) -> areas.isEmpty() ? c.disjunction() : r.get("recepcion").get("area").get("id").in(areas);
    }

    private DetalleRecepcion buscar(UUID id) {
        return repository.findOne(visibles().and((r, q, c) -> c.equal(r.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public DetalleRecepcionResponseDto create(DetalleRecepcionRequestDto request) {
        if (request.recepcionId() == null || request.articuloId() == null) {
            throw new InvalidRequestException("El detalle requiere recepción y artículo.");
        }
        validarCantidad(request.cantidad());
        var recepcion = recepciones.buscar(request.recepcionId());
        var articulo = entidades.bloquear(Articulo.class, request.articuloId());
        if (!Boolean.TRUE.equals(articulo.getActivo())) throw new ConflictException("El artículo está inactivo.");
        if ((request.loteId() != null) != Boolean.TRUE.equals(articulo.getRequiereLote())) {
            throw new InvalidRequestException("Indique lote cuando el artículo lo requiera.");
        }
        var lote = request.loteId() == null ? null : entidades.bloquear(Lote.class, request.loteId());
        if (lote != null && (!articulo.getId().equals(entidades.id(lote.getArticulo()))
                || lote.getOperacionOrigen() != null)) {
            throw new InvalidRequestException("Indique un lote de proveedor correspondiente al artículo.");
        }
        var condicion = RecepcionService.texto(request.condicion());
        if (!"CONFORME".equals(condicion) && !"DANADO".equals(condicion) && !"PENDIENTE_INSPECCION".equals(condicion)) {
            throw new InvalidRequestException("Indique CONFORME, DANADO o PENDIENTE_INSPECCION.");
        }
        var observaciones = RecepcionService.texto(request.observaciones());
        if (!"CONFORME".equals(condicion) && observaciones == null) {
            throw new InvalidRequestException("Describa el daño o el motivo de inspección.");
        }
        var detalle = new DetalleRecepcion();
        detalle.setRecepcion(recepcion);
        detalle.setArticulo(articulo);
        detalle.setLote(lote);
        detalle.setCantidad(request.cantidad());
        detalle.setCantidadEsperada(request.cantidadEsperada());
        detalle.setReferenciaLineaCompra(RecepcionService.texto(request.referenciaLineaCompra()));
        detalle.setCondicion(condicion);
        detalle.setObservaciones(observaciones);
        return respuesta(repository.saveAndFlush(detalle));
    }

    private static void validarCantidad(BigDecimal cantidad) {
        if (cantidad == null || cantidad.signum() <= 0 || cantidad.scale() > 16_383
                || (long) cantidad.precision() - cantidad.scale() > 131_072) {
            throw new InvalidRequestException("La cantidad debe ser positiva y caber en un decimal de inventario.");
        }
    }

    private DetalleRecepcionResponseDto respuesta(DetalleRecepcion detalle) {
        return new DetalleRecepcionResponseDto(detalle.getId(), entidades.id(detalle.getRecepcion()),
                entidades.id(detalle.getArticulo()), entidades.id(detalle.getLote()), detalle.getCantidad(),
                detalle.getCantidadEsperada(), detalle.getReferenciaLineaCompra(),
                detalle.getCondicion(), detalle.getObservaciones());
    }

    @PreAuthorize("denyAll()")
    public DetalleRecepcionResponseDto update(UUID id, DetalleRecepcionRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }
}
