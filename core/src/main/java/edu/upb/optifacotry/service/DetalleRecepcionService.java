package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.DetalleRecepcionRequestDto;
import edu.upb.optifacotry.repository.dto.response.DetalleRecepcionResponseDto;
import edu.upb.optifacotry.repository.entity.Almacen;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.DetalleRecepcion;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.MovimientoInventario;
import edu.upb.optifacotry.repository.entity.Proveedor;
import edu.upb.optifacotry.repository.entity.Recepcion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.DetalleRecepcionRepository;
import edu.upb.optifacotry.repository.repos.MovimientoInventarioRepository;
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
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class DetalleRecepcionService {
    private final DetalleRecepcionRepository repository;
    private final MovimientoInventarioRepository movimientos;
    private final RecepcionService recepciones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public DetalleRecepcionService(DetalleRecepcionRepository repository, RecepcionService recepciones,
                                   PermisosService permisos, EntidadesJpa entidades, MovimientoInventarioRepository movimientos) {
        this.repository = repository;
        this.movimientos = movimientos;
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
        if (request.recepcionId() == null || request.articuloId() == null || request.claveOperacion() == null) {
            throw new InvalidRequestException("El detalle requiere recepción, artículo y clave de operación.");
        }
        validarCantidad(request.cantidad());
        var recepcion = recepciones.bloquearVisible(request.recepcionId());
        var referenciaLinea = recepciones.referencia(request.referenciaLineaCompra(), "referencia de línea de compra");
        var esperada = request.cantidadEsperada();
        var condicion = RecepcionService.texto(request.condicion());
        var nodoObservaciones = request.observaciones();
        if (nodoObservaciones != null && !nodoObservaciones.isNull() && !nodoObservaciones.isString()) {
            throw new InvalidRequestException("Las observaciones deben ser texto.");
        }
        var observaciones = RecepcionService.texto(nodoObservaciones == null || nodoObservaciones.isNull()
                ? null : nodoObservaciones.asString());
        var anterior = repository.findByRecepcion_IdAndClaveOperacion(recepcion.getId(), request.claveOperacion());
        if (anterior.isPresent()) {
            var detalle = anterior.get();
            if (!request.articuloId().equals(entidades.id(detalle.getArticulo()))
                    || !Objects.equals(request.loteId(), entidades.id(detalle.getLote()))
                    || request.cantidad().compareTo(detalle.getCantidad()) != 0
                    || !mismaCantidad(esperada, detalle.getCantidadEsperada())
                    || !Objects.equals(referenciaLinea, recepciones.referencia(detalle.getReferenciaLineaCompra(), "referencia de línea de compra"))
                    || !Objects.equals(condicion, detalle.getCondicion())
                    || !Objects.equals(observaciones, detalle.getObservaciones())) {
                throw new ConflictException("La clave de operación ya está en uso para otro detalle de esta recepción.");
            }
            return respuesta(detalle);
        }
        if (observaciones != null) TextoVisible.exigir(observaciones, "observaciones");
        boolean compra = recepcion.getReferenciaCompra() != null;
        if (compra != (referenciaLinea != null) || compra != (esperada != null)) {
            throw new InvalidRequestException("Una compra requiere referencia de línea y cantidad esperada en cada detalle.");
        }
        if (compra) {
            validarCantidad(esperada);
            entidades.bloquear(Proveedor.class, entidades.id(recepcion.getProveedor()));
        }
        var articulo = entidades.bloquear(Articulo.class, request.articuloId());
        if (!Boolean.TRUE.equals(articulo.getActivo())) throw new ConflictException("El artículo está inactivo.");
        if ((request.loteId() != null) != Boolean.TRUE.equals(articulo.getRequiereLote())) {
            throw new InvalidRequestException("Indique lote cuando el artículo lo requiera.");
        }
        var lote = request.loteId() == null ? null : entidades.bloquear(Lote.class, request.loteId());
        verificarAreaLote(lote, recepcion);
        if (lote != null && (!articulo.getId().equals(entidades.id(lote.getArticulo()))
                || lote.getOperacionOrigen() != null)) {
            throw new InvalidRequestException("Indique un lote de proveedor correspondiente al artículo.");
        }
        if (!"CONFORME".equals(condicion) && !"DANADO".equals(condicion) && !"PENDIENTE_INSPECCION".equals(condicion)) {
            throw new InvalidRequestException("Indique CONFORME, DANADO o PENDIENTE_INSPECCION.");
        }
        if (!"CONFORME".equals(condicion) && observaciones == null) {
            throw new InvalidRequestException("Describa el daño o el motivo de inspección.");
        }
        if (compra) {
            var entregas = entregasDeCompra(recepcion, referenciaLinea);
            if (!lineaCoherente(entregas, articulo.getId(), esperada)) {
                throw new ConflictException("El artículo y la cantidad esperada deben coincidir con las entregas anteriores.");
            }
            if (totalRecibido(entregas).add(request.cantidad()).compareTo(esperada) > 0 && observaciones == null) {
                throw new InvalidRequestException("Documente la diferencia si recibió más que la cantidad esperada.");
            }
        }
        var detalle = new DetalleRecepcion();
        detalle.setRecepcion(recepcion);
        detalle.setClaveOperacion(request.claveOperacion());
        detalle.setArticulo(articulo);
        detalle.setLote(lote);
        detalle.setCantidad(request.cantidad());
        detalle.setCantidadEsperada(request.cantidadEsperada());
        detalle.setReferenciaLineaCompra(referenciaLinea);
        detalle.setCondicion(condicion);
        detalle.setObservaciones(observaciones);
        return respuesta(repository.saveAndFlush(detalle));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public UUID contabilizar(UUID detalleId, UUID almacenId) {
        if (almacenId == null) throw new InvalidRequestException("Indique el almacén de entrada.");
        var visible = buscar(detalleId);
        recepciones.bloquearVisible(entidades.id(visible.getRecepcion()));
        var detalle = entidades.bloquear(DetalleRecepcion.class, detalleId);
        var entradas = movimientos.findTop2ByDetalleRecepcion_IdOrderByIdAsc(detalleId);
        if (entradas.size() > 1) {
            throw new ConflictException("El detalle histórico ya tiene varias contabilizaciones. Consulte su historial.");
        }
        if (!entradas.isEmpty()) {
            var movimiento = entradas.getFirst();
            if (!"ENTRADA".equals(movimiento.getTipo())
                    || !Objects.equals(entidades.id(movimiento.getArticulo()), entidades.id(detalle.getArticulo()))
                    || !Objects.equals(entidades.id(movimiento.getLote()), entidades.id(detalle.getLote()))
                    || detalle.getCantidad() == null || detalle.getCantidad().signum() <= 0
                    || !mismaCantidad(movimiento.getCantidad(), detalle.getCantidad())
                    || movimiento.getOperacionOrden() != null || movimiento.getIntervencion() != null
                    || movimiento.getMovimientoOrigen() != null || movimiento.getReproceso() != null) {
                throw new ConflictException("La entrada histórica no coincide con el artículo, lote, cantidad o contexto del detalle.");
            }
            if (!almacenId.equals(entidades.id(movimiento.getAlmacen()))) {
                throw new ConflictException("El detalle ya se contabilizó en otro almacén.");
            }
            return movimiento.getId();
        }
        if (!"CONFORME".equals(detalle.getCondicion())) {
            throw new ConflictException("Solo se puede contabilizar material conforme.");
        }
        validarCantidad(detalle.getCantidad());
        var articulo = entidades.bloquear(Articulo.class, entidades.id(detalle.getArticulo()));
        var almacen = entidades.bloquear(Almacen.class, almacenId);
        UUID loteId = entidades.id(detalle.getLote());
        var lote = loteId == null ? null : entidades.bloquear(Lote.class, loteId);
        verificarAreaLote(lote, detalle.getRecepcion());
        if (!Boolean.TRUE.equals(articulo.getActivo()) || !Boolean.TRUE.equals(almacen.getActivo())) {
            throw new ConflictException("El artículo y el almacén deben estar activos.");
        }
        if ((lote != null) != Boolean.TRUE.equals(articulo.getRequiereLote())
                || (lote != null && (!articulo.getId().equals(entidades.id(lote.getArticulo()))
                || lote.getOperacionOrigen() != null))) {
            throw new ConflictException("El lote registrado dejó de ser válido para la recepción.");
        }
        var movimiento = new MovimientoInventario();
        movimiento.setTipo("ENTRADA");
        movimiento.setArticulo(articulo);
        movimiento.setAlmacen(almacen);
        movimiento.setLote(lote);
        movimiento.setCantidad(detalle.getCantidad());
        movimiento.setDetalleRecepcion(detalle);
        movimiento.setContabilizacionRecepcion(true);
        movimiento.setResponsable(entidades.referencia(Usuario.class, permisos.actorActual().usuarioId()));
        movimiento.setRegistradoEn(java.time.Instant.now());
        movimiento.setClaveOperacion(UUID.randomUUID());
        return movimientos.saveAndFlush(movimiento).getId();
    }

    private void verificarAreaLote(Lote lote, Recepcion recepcion) {
        if (lote != null && !Objects.equals(entidades.id(recepcion.getArea()), entidades.id(lote.getArea()))) {
            throw new ResourceNotFoundException(lote.getId());
        }
    }

    private static boolean mismaCantidad(BigDecimal primera, BigDecimal segunda) {
        return primera == null ? segunda == null : segunda != null && primera.compareTo(segunda) == 0;
    }

    private static void validarCantidad(BigDecimal cantidad) {
        if (cantidad == null || cantidad.signum() <= 0 || cantidad.scale() > 16_383
                || (long) cantidad.precision() - cantidad.scale() > 131_072) {
            throw new InvalidRequestException("La cantidad debe ser positiva y caber en un decimal de inventario.");
        }
    }

    private List<DetalleRecepcion> entregasDeCompra(Recepcion recepcion, String linea) {
        return repository.entregasDeCompra(
                entidades.id(recepcion.getArea()), entidades.id(recepcion.getProveedor()), recepcion.getReferenciaCompra(), linea);
    }

    private boolean lineaCoherente(List<DetalleRecepcion> entregas, UUID articuloId, BigDecimal esperada) {
        return articuloId != null && esperada != null && esperada.signum() > 0
                && entregas.stream().allMatch(item -> articuloId.equals(entidades.id(item.getArticulo()))
                        && mismaCantidad(esperada, item.getCantidadEsperada())
                        && item.getCantidad() != null && item.getCantidad().signum() > 0);
    }

    private BigDecimal totalRecibido(List<DetalleRecepcion> entregas) {
        return entregas.stream().map(DetalleRecepcion::getCantidad).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private DetalleRecepcionResponseDto respuesta(DetalleRecepcion detalle) {
        var total = detalle.getCantidad();
        BigDecimal pendiente = null;
        if (detalle.getReferenciaLineaCompra() != null && detalle.getCantidadEsperada() != null) {
            var entregas = entregasDeCompra(detalle.getRecepcion(), detalle.getReferenciaLineaCompra());
            if (lineaCoherente(entregas, entidades.id(detalle.getArticulo()), detalle.getCantidadEsperada())) {
                total = totalRecibido(entregas);
                pendiente = detalle.getCantidadEsperada().subtract(total).max(BigDecimal.ZERO);
            } else {
                total = null;
            }
        }
        return new DetalleRecepcionResponseDto(detalle.getId(), entidades.id(detalle.getRecepcion()),
                entidades.id(detalle.getArticulo()), entidades.id(detalle.getLote()), detalle.getCantidad(),
                detalle.getCantidadEsperada(), detalle.getReferenciaLineaCompra(),
                detalle.getCondicion(), detalle.getObservaciones(), total, pendiente);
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
