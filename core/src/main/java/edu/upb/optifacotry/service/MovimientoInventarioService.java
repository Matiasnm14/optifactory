package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.MovimientoInventarioRequestDto;
import edu.upb.optifacotry.repository.dto.request.TrabajoIntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.response.MovimientoInventarioResponseDto;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.DecisionLote;
import edu.upb.optifacotry.repository.entity.DisposicionLote;
import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.MovimientoInventario;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.TipoMovimientoInventario;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.UsoInventario;
import edu.upb.optifacotry.repository.repos.DisposicionLoteRepository;
import edu.upb.optifacotry.repository.repos.MovimientoInventarioRepository;
import edu.upb.optifacotry.repository.repos.AlmacenRepository;
import edu.upb.optifacotry.repository.repos.IntervencionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class MovimientoInventarioService {

    private final MovimientoInventarioRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final JdbcTemplate jdbc;
    private final AlmacenRepository almacenes;
    private final IntervencionRepository intervenciones;
    private final DisposicionLoteRepository disposiciones;
    private final ContextoCalidadLote contextoCalidad;
    private final SaldoInventarioCalidad saldos;

    public MovimientoInventarioService(MovimientoInventarioRepository repository,
                                       PermisosService permisos,
                                       EntidadesJpa entidades, JdbcTemplate jdbc, AlmacenRepository almacenes,
                                       IntervencionRepository intervenciones, DisposicionLoteRepository disposiciones,
                                       ContextoCalidadLote contextoCalidad, SaldoInventarioCalidad saldos) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.jdbc = jdbc;
        this.almacenes = almacenes;
        this.intervenciones = intervenciones;
        this.disposiciones = disposiciones;
        this.contextoCalidad = contextoCalidad;
        this.saldos = saldos;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<MovimientoInventarioResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                MovimientoInventarioRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public MovimientoInventarioResponseDto findById(UUID id) {
        var filtro = MovimientoInventarioRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public MovimientoInventarioResponseDto create(MovimientoInventarioRequestDto request) {
        return toResponse(registrar(request, null));
    }

    // Solo se llama desde el alta de trabajos, con sus permisos y su transacción.
    MovimientoInventario registrarConsumoMantenimiento(UUID intervencionId,
            TrabajoIntervencionRequestDto.Repuesto repuesto) {
        return registrar(new MovimientoInventarioRequestDto(TipoMovimientoInventario.SALIDA.name(),
                repuesto.articuloId(), repuesto.loteId(), repuesto.almacenId(), repuesto.cantidad(),
                null, intervencionId, null, null, null, null, UUID.randomUUID(), null), null);
    }

    // La confirmación autorizada proporciona el alcance y la cantidad exactos de la salida.
    MovimientoInventario registrarSalidaCalidad(DisposicionLote disposicion, UUID claveOperacion) {
        var bloqueo = disposicion.getBloqueo();
        return registrar(new MovimientoInventarioRequestDto(TipoMovimientoInventario.SALIDA.name(),
                entidades.id(bloqueo.getLote().getArticulo()), entidades.id(bloqueo.getLote()),
                entidades.id(bloqueo.getAlmacen()), disposicion.getCantidad(), null, null,
                null, null, null, null, claveOperacion, null), disposicion);
    }

    private MovimientoInventario registrar(MovimientoInventarioRequestDto request, DisposicionLote salidaCalidad) {
        var actor = permisos.actorActual();
        var tipo = tipoDe(request.tipo());
        if (request.articuloId() == null || request.almacenId() == null || request.claveOperacion() == null) {
            throw new InvalidRequestException("El movimiento requiere artículo, almacén y clave de operación.");
        }
        SaldoInventarioCalidad.validarCantidad(request.cantidad());
        // Mismo orden que en el alta de trabajos: intervención antes de artículo.
        if (tipo == TipoMovimientoInventario.SALIDA && request.intervencionId() != null) {
            verificarIntervencion(request.intervencionId(), actor.areas());
            entidades.bloquear(Intervencion.class, request.intervencionId());
        }
        // Las altas de un mismo artículo comparten el bloqueo hasta contabilizarse.
        var articulo = entidades.bloquear(Articulo.class, request.articuloId());
        var movimiento = new MovimientoInventario();
        movimiento.setTipo(tipo.name());
        movimiento.setArticulo(articulo);
        movimiento.setAlmacen(almacenes.findById(request.almacenId())
                .orElseThrow(() -> new ResourceNotFoundException(request.almacenId())));
        movimiento.setLote(entidades.referencia(Lote.class, request.loteId()));
        movimiento.setCantidad(request.cantidad());
        aplicarContexto(request, tipo, movimiento, actor.areas());
        if (movimiento.getLote() != null) {
            contextoCalidad.protegerOrigenAlDarDeAltaHistorial(movimiento.getLote());
        }
        verificarAmbito(movimiento, actor.areas());
        movimiento.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        movimiento.setClaveOperacion(request.claveOperacion());
        var anterior = repository.findByClaveOperacion(request.claveOperacion());
        if (anterior.isPresent()) {
            if (salidaCalidad != null || disposiciones.existsByMovimiento_IdAndClaveOperacionIsNotNull(anterior.get().getId())) {
                throw new ConflictException("La clave de operación ya está en uso.");
            }
            verificarReintento(anterior.get(), movimiento);
            return anterior.get();
        }
        validarExistencias(tipo, movimiento, salidaCalidad);
        movimiento.setRegistradoEn(Instant.now());
        var guardado = repository.saveAndFlush(movimiento);
        entidades.refrescar(guardado);
        return guardado;
    }

    private void verificarReintento(MovimientoInventario anterior, MovimientoInventario solicitado) {
        if (!Objects.equals(anterior.getTipo(), solicitado.getTipo())
                || !Objects.equals(entidades.id(anterior.getResponsable()), entidades.id(solicitado.getResponsable()))
                || !Objects.equals(entidades.id(anterior.getArticulo()), entidades.id(solicitado.getArticulo()))
                || !Objects.equals(entidades.id(anterior.getAlmacen()), entidades.id(solicitado.getAlmacen()))
                || !Objects.equals(entidades.id(anterior.getLote()), entidades.id(solicitado.getLote()))
                || !Objects.equals(entidades.id(anterior.getOperacionOrden()), entidades.id(solicitado.getOperacionOrden()))
                || !Objects.equals(entidades.id(anterior.getIntervencion()), entidades.id(solicitado.getIntervencion()))
                || !Objects.equals(entidades.id(anterior.getMovimientoOrigen()), entidades.id(solicitado.getMovimientoOrigen()))
                || !Objects.equals(entidades.id(anterior.getReproceso()), entidades.id(solicitado.getReproceso()))
                || anterior.getDetalleRecepcion() != null || anterior.getCantidad() == null
                || anterior.getCantidad().compareTo(solicitado.getCantidad()) != 0) {
            throw new ConflictException("La clave de operación ya está en uso.");
        }
    }

    private void validarExistencias(TipoMovimientoInventario tipo, MovimientoInventario movimiento,
                                     DisposicionLote salidaCalidad) {
        var articulo = movimiento.getArticulo();
        var lote = movimiento.getLote();
        if (!Boolean.TRUE.equals(movimiento.getAlmacen().getActivo())
                || (tipo != TipoMovimientoInventario.DEVOLUCION && !Boolean.TRUE.equals(articulo.getActivo()))) {
            throw new ConflictException("El almacén debe estar activo. Una entrada o salida requiere un artículo activo.");
        }
        UUID articuloId = entidades.id(articulo);
        if (tipo != TipoMovimientoInventario.DEVOLUCION
                && ((lote != null) != Boolean.TRUE.equals(articulo.getRequiereLote())
                || (lote != null && !articuloId.equals(entidades.id(lote.getArticulo()))))) {
            throw new InvalidRequestException("Indique un lote que corresponda al artículo cuando sea requerido.");
        }
        if (tipo == TipoMovimientoInventario.DEVOLUCION) {
            var salida = movimiento.getMovimientoOrigen();
            var devuelto = jdbc.queryForObject("""
                    SELECT coalesce(sum(cantidad), 0) FROM movimientos_inventario
                    WHERE movimiento_origen_id = ? AND tipo = 'DEVOLUCION'
                    """, BigDecimal.class, entidades.id(salida));
            if (salida.getCantidad() == null
                    || devuelto.add(movimiento.getCantidad()).compareTo(salida.getCantidad()) > 0) {
                throw new ConflictException("La devolución supera la cantidad pendiente de devolver.");
            }
        }
        if (tipo == TipoMovimientoInventario.SALIDA) {
            validarDestino(movimiento);
            validarSalida(movimiento, salidaCalidad);
        }
    }

    private void validarDestino(MovimientoInventario movimiento) {
        UUID intervencionId = entidades.id(movimiento.getIntervencion());
        if (intervencionId != null && EstadoIntervencion.COMPLETADA.name().equals(movimiento.getIntervencion().getEstado())) {
            throw new ConflictException("La intervención completada no admite salidas nuevas.");
        }
        var operacion = movimiento.getOperacionOrden();
        if (operacion != null) {
            UUID ordenId = entidades.id(operacion.getOrden());
            if (ordenId == null || !"EN_PRODUCCION".equals(
                    entidades.bloquear(OrdenProduccion.class, ordenId).getEstado())) {
                throw new ConflictException("La orden debe estar en producción para registrar una salida.");
            }
            exigirMaterialRequerido(operacion, entidades.id(movimiento.getArticulo()));
        }
    }

    void exigirMaterialRequerido(OperacionOrden operacion, UUID articuloId) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM materiales_requeridos WHERE operacion_id = ? AND articulo_id = ?)
                """, Boolean.class, entidades.id(operacion.getOperacionProducto()), articuloId))) {
            throw new InvalidRequestException("El artículo no está entre los materiales requeridos de la operación.");
        }
    }

    private void validarSalida(MovimientoInventario movimiento, DisposicionLote salidaCalidad) {
        UsoInventario uso = movimiento.getOperacionOrden() != null ? UsoInventario.CONSUMO_PRODUCCION
                : movimiento.getIntervencion() != null ? UsoInventario.CONSUMO_MANTENIMIENTO : UsoInventario.SALIDA_GENERAL;
        UUID bloqueoExento = null;
        if (salidaCalidad != null) {
            // Una ejecución física respeta los otros bloqueos para cualquier uso.
            bloqueoExento = entidades.id(salidaCalidad.getBloqueo());
            uso = null;
        } else if (movimiento.getReproceso() != null) {
            bloqueoExento = validarReproceso(movimiento);
        }
        BigDecimal limite = saldos.utilizable(entidades.id(movimiento.getArticulo()), entidades.id(movimiento.getAlmacen()),
                entidades.id(movimiento.getLote()), false, null, uso, bloqueoExento,
                bloqueoExento == null ? BigDecimal.ZERO : movimiento.getCantidad());
        if (movimiento.getCantidad().compareTo(limite) > 0) {
            throw new ConflictException("La salida supera la cantidad utilizable verificable.");
        }
    }

    private UUID validarReproceso(MovimientoInventario movimiento) {
        var reproceso = movimiento.getReproceso();
        var bloqueo = reproceso.getBloqueo();
        if (reproceso.getClaveOperacion() == null || !DecisionLote.REPROCESO.name().equals(reproceso.getDecision())
                || !Objects.equals(entidades.id(bloqueo.getLote()), entidades.id(movimiento.getLote()))
                || !Objects.equals(entidades.id(bloqueo.getAlmacen()), entidades.id(movimiento.getAlmacen()))
                || !Objects.equals(entidades.id(reproceso.getOperacionOrden()), entidades.id(movimiento.getOperacionOrden()))) {
            throw new InvalidRequestException("La autorización de reproceso no corresponde a este lote, almacén u operación.");
        }
        ContextoCalidadLote.exigirSinReservaVigente(bloqueo);
        if (movimiento.getCantidad().compareTo(contextoCalidad.saldoReproceso(reproceso.getId())) > 0) {
            throw new ConflictException("La salida supera el saldo autorizado para reproceso.");
        }
        return bloqueo.getId();
    }

    BigDecimal saldoUtilizable(UUID articulo, UUID almacen, UUID lote, boolean sinAsignar, UUID excluirReserva) {
        return saldos.utilizable(articulo, almacen, lote, sinAsignar, excluirReserva, UsoInventario.RESERVA,
                null, BigDecimal.ZERO);
    }

    private TipoMovimientoInventario tipoDe(String tipo) {
        try {
            return TipoMovimientoInventario.valueOf(tipo == null ? "" : tipo);
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("El tipo debe ser ENTRADA, SALIDA o DEVOLUCION.");
        }
    }

    private void aplicarContexto(MovimientoInventarioRequestDto request, TipoMovimientoInventario tipo,
                                 MovimientoInventario movimiento, Set<UUID> areas) {
        boolean destino = request.operacionOrdenId() != null || request.intervencionId() != null;
        if (request.reprocesoId() != null) {
            if (tipo != TipoMovimientoInventario.SALIDA || request.operacionOrdenId() == null
                    || request.intervencionId() != null) {
                throw new InvalidRequestException("El reproceso se indica en una salida para su operación de orden.");
            }
            movimiento.setReproceso(contextoCalidad.disposicionVisible(request.reprocesoId(), areas));
        }
        if (request.detalleRecepcionId() != null) {
            throw new InvalidRequestException("Los detalles de recepción se aplican desde el flujo de recepciones.");
        }
        if (tipo == TipoMovimientoInventario.DEVOLUCION) {
            if (destino || request.movimientoOrigenId() == null) {
                throw new InvalidRequestException("La devolución requiere una salida de origen y hereda su destino.");
            }
            var origen = repository.findById(request.movimientoOrigenId())
                    .orElseThrow(() -> new ResourceNotFoundException(request.movimientoOrigenId()));
            verificarAmbito(origen, areas);
            if (disposiciones.existsByMovimiento_Id(origen.getId())) {
                throw new ConflictException("Una salida de disposición de calidad no admite devolución genérica.");
            }
            if (!TipoMovimientoInventario.SALIDA.name().equals(origen.getTipo())
                    || !request.articuloId().equals(entidades.id(origen.getArticulo()))
                    || !request.almacenId().equals(entidades.id(origen.getAlmacen()))
                    || !Objects.equals(request.loteId(), entidades.id(origen.getLote()))) {
                throw new InvalidRequestException("La devolución debe coincidir con el artículo, almacén y lote de la salida.");
            }
            movimiento.setMovimientoOrigen(origen);
            movimiento.setOperacionOrden(origen.getOperacionOrden());
            movimiento.setIntervencion(origen.getIntervencion());
            movimiento.setReproceso(origen.getReproceso());
        } else {
            if (request.movimientoOrigenId() != null || (tipo == TipoMovimientoInventario.ENTRADA && destino)
                    || (request.operacionOrdenId() != null && request.intervencionId() != null)) {
                throw new InvalidRequestException("Las referencias no corresponden al tipo de movimiento.");
            }
            movimiento.setOperacionOrden(entidades.referencia(OperacionOrden.class, request.operacionOrdenId()));
            movimiento.setIntervencion(entidades.referencia(Intervencion.class, request.intervencionId()));
        }
    }

    private void verificarAmbito(MovimientoInventario movimiento, Set<UUID> areas) {
        UUID intervencionId = entidades.id(movimiento.getIntervencion());
        if (intervencionId != null) verificarIntervencion(intervencionId, areas);
        AmbitoAreas.verificar(areas, () -> {
            var lote = movimiento.getLote();
            var origen = lote == null ? null : lote.getOperacionOrigen();
            var operacion = movimiento.getOperacionOrden();
            UUID areaLote = lote == null ? null : contextoCalidad.area(lote);
            if (origen == null && areaLote == null && operacion == null) return List.copyOf(areas);
            return AmbitoAreas.presentes(areaLote, area(operacion == null ? null : operacion.getOrden()));
        });
    }

    private void verificarIntervencion(UUID id, Set<UUID> areas) {
        if (!intervenciones.exists(IntervencionRepository.visibles(areas)
                .and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))) {
            throw new ResourceNotFoundException(id);
        }
    }

    private UUID area(OrdenProduccion orden) {
        return orden == null ? null : entidades.id(orden.getArea());
    }

    @PreAuthorize("denyAll()")
    public MovimientoInventarioResponseDto update(UUID id, MovimientoInventarioRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    private MovimientoInventarioResponseDto toResponse(MovimientoInventario entity) {
        return new MovimientoInventarioResponseDto(
            entity.getId(),
            entity.getTipo(),
            entidades.id(entity.getArticulo()),
            entidades.id(entity.getLote()),
            entidades.id(entity.getAlmacen()),
            entity.getCantidad(),
            entidades.id(entity.getOperacionOrden()),
            entidades.id(entity.getIntervencion()),
            entidades.id(entity.getDetalleRecepcion()),
            entidades.id(entity.getMovimientoOrigen()),
            entidades.id(entity.getResponsable()),
            entity.getRegistradoEn(),
            entity.getClaveOperacion(),
            entidades.id(entity.getReproceso())
        );
    }
}
