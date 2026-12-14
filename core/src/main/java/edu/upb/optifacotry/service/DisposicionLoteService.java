package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.AnularDisposicionLoteRequestDto;
import edu.upb.optifacotry.repository.dto.request.ConciliarDisposicionLoteRequestDto;
import edu.upb.optifacotry.repository.dto.request.ConfirmarDisposicionLoteRequestDto;
import edu.upb.optifacotry.repository.dto.request.DisposicionLoteRequestDto;
import edu.upb.optifacotry.repository.dto.response.DisposicionLoteResponseDto;
import edu.upb.optifacotry.repository.dto.response.DisposicionLoteResponseDto.Ajuste;
import edu.upb.optifacotry.repository.dto.response.DisposicionLoteResponseDto.Estado;
import edu.upb.optifacotry.repository.dto.response.DisposicionLoteResponseDto.TipoAjuste;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.BloqueoLote;
import edu.upb.optifacotry.repository.entity.DecisionLote;
import edu.upb.optifacotry.repository.entity.DisposicionLote;
import edu.upb.optifacotry.repository.entity.MovimientoInventario;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.TipoMovimientoInventario;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.DisposicionLoteRepository;
import edu.upb.optifacotry.repository.repos.MovimientoInventarioRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class DisposicionLoteService {
    private final DisposicionLoteRepository repository;
    private final MovimientoInventarioRepository movimientosRepository;
    private final MovimientoInventarioService movimientos;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final ContextoCalidadLote contexto;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate consultas;

    public DisposicionLoteService(DisposicionLoteRepository repository, MovimientoInventarioRepository movimientosRepository,
                                 MovimientoInventarioService movimientos, PermisosService permisos, EntidadesJpa entidades,
                                 ContextoCalidadLote contexto, JdbcTemplate jdbc) {
        this.repository = repository;
        this.movimientosRepository = movimientosRepository;
        this.movimientos = movimientos;
        this.permisos = permisos;
        this.entidades = entidades;
        this.contexto = contexto;
        this.jdbc = jdbc;
        this.consultas = new NamedParameterJdbcTemplate(jdbc);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<DisposicionLoteResponseDto> findAll(UUID bloqueoId, Pageable pageable) {
        var areas = permisos.actorActual().areas();
        var filtro = DisposicionLoteRepository.visibles(areas);
        if (bloqueoId != null) {
            contexto.bloqueoVisible(bloqueoId, areas);
            filtro = filtro.and((r, c, b) -> b.equal(r.get("bloqueo").get("id"), bloqueoId));
        }
        var pagina = repository.findAll(filtro, pageable);
        var detalles = cargarDetalles(pagina.stream().map(DisposicionLote::getId).toList());
        return pagina.map(d -> toResponse(d, detalles.get(d.getId())));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DisposicionLoteResponseDto findById(UUID id) {
        return toResponse(contexto.disposicionVisible(id, permisos.actorActual().areas()));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public DisposicionLoteResponseDto create(DisposicionLoteRequestDto request) {
        var actor = permisos.actorActual();
        var bloqueo = contexto.bloqueoVisible(request.bloqueoId(), actor.areas());
        var articulo = contexto.bloquearArticulo(bloqueo.getLote());
        SaldoInventarioCalidad.validarCantidad(request.cantidad());
        String justificacion = ContextoCalidadLote.textoVisible(request.justificacion(), "justificación");
        var anterior = repository.findByClaveOperacion(request.claveOperacion());
        if (anterior.isPresent()) {
            verificarReintento(anterior.get(), request, actor.usuarioId(), justificacion);
            return toResponse(anterior.get());
        }

        var disposicion = new DisposicionLote();
        disposicion.setBloqueo(bloqueo);
        disposicion.setDecision(request.decision().name());
        disposicion.setCantidad(request.cantidad());
        disposicion.setJustificacion(justificacion);
        disposicion.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        disposicion.setDecididaEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        disposicion.setClaveOperacion(request.claveOperacion());
        verificarTransicion(disposicion, request, articulo);

        return toResponse(repository.saveAndFlush(disposicion));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public DisposicionLoteResponseDto confirmar(UUID id, ConfirmarDisposicionLoteRequestDto request) {
        var actor = permisos.actorActual();
        var disposicion = bloquearDisposicion(id, actor);
        if (!esSalidaActual(disposicion)) {
            throw new InvalidRequestException("Solo se pueden confirmar devoluciones a proveedor o descartes actuales.");
        }
        if (ajusteDe(id) != null) {
            throw new ConflictException("La salida de esta disposición fue anulada.");
        }
        var existente = disposicion.getMovimiento();
        if (existente != null) {
            if (!request.claveOperacion().equals(existente.getClaveOperacion())
                    || !actor.usuarioId().equals(entidades.id(existente.getResponsable()))) {
                throw new ConflictException("La disposición ya se confirmó con otra operación.");
            }
            return toResponse(disposicion);
        }
        var bloqueo = disposicion.getBloqueo();
        UUID almacenId = entidades.id(bloqueo.getAlmacen());
        if (almacenId == null) {
            throw new InvalidRequestException("La salida de Calidad requiere un almacén identificado en el bloqueo.");
        }
        ContextoCalidadLote.exigirSinReservaVigente(bloqueo);
        var retirada = jdbc.query("""
                SELECT cantidad FROM cruces_recepcion_calidad WHERE id = ? AND almacen_id = ?
                """, rs -> rs.next() ? rs.getBigDecimal(1).min(disposicion.getCantidad()) : BigDecimal.ZERO,
                bloqueo.getId(), almacenId);
        var salida = movimientos.registrarSalidaCalidad(disposicion, request.claveOperacion());
        disposicion.setMovimiento(salida);
        if (retirada.signum() > 0 && disposicion.getReprocesoOrigen() == null) {
            disposicion.setCantidadRecepcion(retirada);
        }
        repository.flush();
        return toResponse(disposicion);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public DisposicionLoteResponseDto anular(UUID id, AnularDisposicionLoteRequestDto request) {
        var actor = permisos.actorActual();
        var disposicion = bloquearDisposicion(id, actor);
        if (!esSalidaActual(disposicion) || disposicion.getMovimiento() != null) {
            throw new ConflictException("Solo se pueden anular descartes o devoluciones pendientes de ejecución.");
        }
        registrarAjuste(disposicion, TipoAjuste.ANULACION, request.claveOperacion(), request.justificacion(), actor, null);
        return toResponse(disposicion);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD', 'INVENTARIO')")
    @Transactional
    public DisposicionLoteResponseDto conciliar(UUID id, ConciliarDisposicionLoteRequestDto request) {
        var actor = permisos.actorActual();
        boolean conSalida = request.movimientoId() != null;
        if (!actor.roles().contains(conSalida ? "INVENTARIO" : "CALIDAD")) {
            throw new ForbiddenOperationException("Inventario acredita salidas físicas y Calidad certifica su ausencia.");
        }
        var disposicion = bloquearDisposicion(id, actor);
        if (!requiereConciliacion(disposicion)) {
            throw new InvalidRequestException("La conciliación requiere una decisión histórica con cantidad positiva pendiente de acreditar.");
        }
        var tipo = conSalida ? TipoAjuste.CONCILIACION_CON_SALIDA : TipoAjuste.CONCILIACION_SIN_SALIDA;
        registrarAjuste(disposicion, tipo, request.claveOperacion(), request.justificacion(), actor, request.movimientoId());
        return toResponse(disposicion);
    }

    private DisposicionLote bloquearDisposicion(UUID id, PermisosService.Actor actor) {
        var disposicion = contexto.disposicionVisible(id, actor.areas());
        contexto.bloquearArticulo(disposicion.getBloqueo().getLote());
        entidades.refrescar(disposicion);
        return disposicion;
    }

    private void registrarAjuste(DisposicionLote disposicion, TipoAjuste tipo, UUID clave, String justificacion,
                                 PermisosService.Actor actor, UUID movimientoId) {
        String motivo = ContextoCalidadLote.textoVisible(justificacion, "justificación");
        var anterior = ajusteDe(disposicion.getId());
        if (anterior != null) {
            if (anterior.tipo() != tipo || !anterior.claveOperacion().equals(clave)
                    || !anterior.responsableId().equals(actor.usuarioId()) || !anterior.justificacion().equals(motivo)
                    || !Objects.equals(movimientoId, entidades.id(disposicion.getMovimiento()))) {
                throw new ConflictException("La disposición ya tiene un ajuste registrado.");
            }
            return;
        }
        if (movimientoId != null) {
            disposicion.setMovimiento(verificarSalidaHistorica(disposicion, movimientoId, actor));
            repository.flush();
        }
        int registrados = jdbc.update("""
                INSERT INTO ajustes_disposiciones_lote
                    (disposicion_id, clave_operacion, tipo, justificacion, responsable_id)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, disposicion.getId(), clave, tipo.name(), motivo, actor.usuarioId());
        if (registrados == 0) {
            throw new ConflictException("La clave operativa del ajuste ya está en uso.");
        }
    }

    private MovimientoInventario verificarSalidaHistorica(DisposicionLote disposicion, UUID movimientoId,
                                                           PermisosService.Actor actor) {
        var filtro = MovimientoInventarioRepository.visibles(actor.areas());
        var salida = movimientosRepository.findOne(filtro.and((r, c, b) -> b.equal(r.get("id"), movimientoId)))
                .orElseThrow(() -> new ResourceNotFoundException(movimientoId));
        var bloqueo = disposicion.getBloqueo();
        UUID almacenBloqueo = entidades.id(bloqueo.getAlmacen());
        UUID almacenSalida = entidades.id(salida.getAlmacen());
        String decision = decisionHistorica(disposicion);
        boolean destinoInvalido = switch (decision) {
            case "REPROCESO" -> salida.getOperacionOrden() == null;
            case "DEVOLUCION", "DESCARTE" -> salida.getOperacionOrden() != null;
            default -> false;
        };
        if (!TipoMovimientoInventario.SALIDA.name().equals(salida.getTipo())
                || !Objects.equals(entidades.id(bloqueo.getLote().getArticulo()), entidades.id(salida.getArticulo()))
                || !Objects.equals(entidades.id(bloqueo.getLote()), entidades.id(salida.getLote()))
                || almacenSalida == null || (almacenBloqueo != null && !almacenBloqueo.equals(almacenSalida))
                || salida.getCantidad() == null || disposicion.getCantidad() == null || salida.getCantidad().signum() <= 0
                || salida.getCantidad().compareTo(disposicion.getCantidad()) != 0
                || salida.getRegistradoEn() == null
                || (bloqueo.getBloqueadoEn() != null && salida.getRegistradoEn().isBefore(bloqueo.getBloqueadoEn()))
                || destinoInvalido || salida.getIntervencion() != null
                || salida.getReproceso() != null || repository.existsByMovimiento_Id(movimientoId)
                || movimientosRepository.existsByMovimientoOrigen_IdAndTipo(movimientoId, TipoMovimientoInventario.DEVOLUCION.name())) {
            throw new ConflictException("La salida registrada no acredita la ejecución de esta disposición histórica.");
        }
        return salida;
    }

    private Ajuste ajusteDe(UUID id) {
        return jdbc.query("""
                SELECT tipo, justificacion, responsable_id, registrada_en, clave_operacion
                FROM ajustes_disposiciones_lote WHERE disposicion_id = ?
                """, rs -> rs.next() ? leerAjuste(rs) : null, id);
    }

    private static Ajuste leerAjuste(ResultSet rs) throws SQLException {
        String tipo = rs.getString("tipo");
        return tipo == null ? null : new Ajuste(TipoAjuste.valueOf(tipo), rs.getString("justificacion"),
                rs.getObject("responsable_id", UUID.class), rs.getTimestamp("registrada_en").toInstant(),
                rs.getObject("clave_operacion", UUID.class));
    }

    private static boolean esSalidaActual(DisposicionLote d) {
        return d.getClaveOperacion() != null && DecisionLote.valueOf(d.getDecision()).requiereSalida();
    }

    private static String decisionHistorica(DisposicionLote d) {
        return d.getDecision() == null ? "" : d.getDecision().replaceAll("^ +| +$", "").toUpperCase(Locale.ROOT);
    }

    private static boolean requiereConciliacion(DisposicionLote d) {
        return d.getClaveOperacion() == null && d.getCantidad() != null && d.getCantidad().signum() > 0
                && !DecisionLote.LIBERACION.name().equals(decisionHistorica(d));
    }

    private void verificarTransicion(DisposicionLote disposicion, DisposicionLoteRequestDto request, Articulo articulo) {
        var bloqueo = disposicion.getBloqueo();
        var almacen = bloqueo.getAlmacen();
        boolean requiereStock = request.decision().requiereSalida() || request.decision() == DecisionLote.REPROCESO;
        if (requiereStock && almacen == null) {
            throw new ConflictException("La ejecución requiere un bloqueo con almacén identificado.");
        }
        if (request.decision() == DecisionLote.REPROCESO) {
            if (request.operacionOrdenId() == null || request.reprocesoOrigenId() != null) {
                throw new InvalidRequestException("La autorización de reproceso requiere una operación de orden.");
            }
            // Comparte el bloqueo con la edición de la orden y operación de catálogo de este destino.
            var operacion = entidades.bloquear(OperacionOrden.class, request.operacionOrdenId());
            if (!Objects.equals(contexto.area(bloqueo.getLote()), contexto.area(operacion))) {
                throw new ResourceNotFoundException(request.operacionOrdenId());
            }
            ContextoCalidadLote.exigirArticuloActivo(articulo);
            contexto.exigirOrdenEnProduccion(operacion);
            movimientos.exigirMaterialRequerido(operacion, articulo.getId());
            disposicion.setOperacionOrden(operacion);
        } else if (request.operacionOrdenId() != null) {
            throw new InvalidRequestException("La operación de orden solo se indica para autorizar el reproceso.");
        }

        BigDecimal pendiente = request.reprocesoOrigenId() == null ? pendienteDecision(bloqueo)
                : vincularReproceso(disposicion, request.reprocesoOrigenId());
        if (pendiente == null || request.cantidad().compareTo(pendiente) > 0) {
            throw new ConflictException("La cantidad supera el saldo pendiente de la decisión.");
        }
        if (requiereStock) {
            entidades.refrescarParaLectura(almacen);
            ContextoCalidadLote.exigirAlmacenActivo(almacen);
            // Una disposición hija reutiliza el saldo físico ya comprometido para el reproceso.
            BigDecimal cantidadAdicional = request.reprocesoOrigenId() == null ? request.cantidad() : BigDecimal.ZERO;
            verificarSaldoFisico(bloqueo, cantidadAdicional, request.decision().requiereSalida());
        }
    }

    private void verificarSaldoFisico(BloqueoLote bloqueo, BigDecimal cantidad, boolean salida) {
        UUID articuloId = entidades.id(bloqueo.getLote().getArticulo());
        UUID almacenId = entidades.id(bloqueo.getAlmacen());
        UUID loteId = entidades.id(bloqueo.getLote());
        var saldo = jdbc.query("""
                WITH compromisos AS (
                    SELECT b.id, least(b.vigente, b.cantidad_asignada) AS asignada,
                           b.pendiente_ejecucion, coalesce(c.cantidad, 0) AS retenida
                    FROM saldos_bloqueo_lote b
                    LEFT JOIN cruces_recepcion_calidad c ON c.id = b.id AND c.almacen_id = ?
                    WHERE b.lote_id = ? AND (b.almacen_id = ? OR b.almacen_id IS NULL)
                )
                SELECT s.existentes - coalesce(q.cantidad, 0)
                    - (SELECT coalesce(sum(asignada - least(retenida, pendiente_ejecucion)), 0) FROM compromisos)
                    + (SELECT CASE WHEN ? THEN greatest(retenida - pendiente_ejecucion, 0) ELSE 0 END
                       FROM compromisos WHERE id = ?) AS pendientes_cubiertas
                FROM saldo_inventario_calidad(?, ?, ?, 'CALIDAD', NULL, NULL, 0) s
                LEFT JOIN entradas_recepcion_restringidas q ON q.articulo_id = s.articulo_id
                    AND q.almacen_id = s.almacen_id AND q.lote_id = s.lote_id
                WHERE s.lote_id = ?
                """, rs -> rs.next() ? rs.getBigDecimal("pendientes_cubiertas") : null,
                almacenId, loteId, almacenId, salida, bloqueo.getId(), articuloId, almacenId, loteId, loteId);
        if (saldo == null || cantidad.compareTo(saldo) > 0) {
            throw new ConflictException("El saldo físico del lote no cubre las cantidades pendientes de salida, reproceso y conciliación.");
        }
    }

    private BigDecimal pendienteDecision(BloqueoLote bloqueo) {
        return jdbc.queryForObject("SELECT pendiente FROM saldos_bloqueo_lote WHERE id = ?",
                BigDecimal.class, bloqueo.getId());
    }

    private BigDecimal vincularReproceso(DisposicionLote disposicion, UUID reprocesoId) {
        var reproceso = repository.findById(reprocesoId)
                .filter(d -> disposicion.getBloqueo().getId().equals(entidades.id(d.getBloqueo()))
                        && DecisionLote.REPROCESO.name().equals(d.getDecision()) && d.getClaveOperacion() != null)
                .orElseThrow(() -> new ResourceNotFoundException(reprocesoId));
        disposicion.setReprocesoOrigen(reproceso);
        return contexto.saldoReproceso(reprocesoId);
    }

    private void verificarReintento(DisposicionLote anterior, DisposicionLoteRequestDto request, UUID actor,
                                    String justificacion) {
        if (!request.bloqueoId().equals(entidades.id(anterior.getBloqueo()))
                || !actor.equals(entidades.id(anterior.getResponsable()))
                || !request.decision().name().equals(anterior.getDecision())
                || request.cantidad().compareTo(anterior.getCantidad()) != 0
                || !justificacion.equals(anterior.getJustificacion())
                || !Objects.equals(request.reprocesoOrigenId(), entidades.id(anterior.getReprocesoOrigen()))
                || !Objects.equals(request.operacionOrdenId(), entidades.id(anterior.getOperacionOrden()))) {
            throw new ConflictException("La clave de operación ya está en uso.");
        }
    }

    @PreAuthorize("denyAll()")
    public DisposicionLoteResponseDto update(UUID id, DisposicionLoteRequestDto request) {
        throw new ForbiddenOperationException("Las disposiciones de calidad son inmutables.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("Las disposiciones de calidad son inmutables.");
    }

    private DisposicionLoteResponseDto toResponse(DisposicionLote d) {
        return toResponse(d, cargarDetalles(List.of(d.getId())).get(d.getId()));
    }

    private Map<UUID, Detalle> cargarDetalles(List<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        return consultas.query("""
                SELECT d.id, a.tipo, a.justificacion, a.responsable_id, a.registrada_en, a.clave_operacion,
                       m.responsable_id AS confirmado_por, m.registrado_en AS confirmada_en, r.disponible
                FROM disposiciones_lote d
                LEFT JOIN ajustes_disposiciones_lote a ON a.disposicion_id = d.id
                LEFT JOIN movimientos_inventario m ON m.id = d.movimiento_id
                LEFT JOIN saldos_reproceso_lote r ON r.id = d.id
                WHERE d.id IN (:ids)
                """, Map.of("ids", ids), rs -> {
            var detalles = new HashMap<UUID, Detalle>();
            while (rs.next()) {
                var fechaConfirmacion = rs.getTimestamp("confirmada_en");
                detalles.put(rs.getObject("id", UUID.class), new Detalle(leerAjuste(rs),
                        rs.getObject("confirmado_por", UUID.class),
                        fechaConfirmacion == null ? null : fechaConfirmacion.toInstant(), rs.getBigDecimal("disponible")));
            }
            return detalles;
        });
    }

    private DisposicionLoteResponseDto toResponse(DisposicionLote d, Detalle detalle) {
        Estado estado = estado(d, detalle.ajuste());
        return new DisposicionLoteResponseDto(d.getId(), entidades.id(d.getBloqueo()), d.getCantidad(),
                d.getCantidadNoFinita(), d.getDecision(),
                d.getJustificacion(), entidades.id(d.getResponsable()), d.getDecididaEn(), d.getClaveOperacion(),
                entidades.id(d.getReprocesoOrigen()), entidades.id(d.getOperacionOrden()), entidades.id(d.getMovimiento()),
                detalle.confirmadoPor(), detalle.confirmadaEn(), detalle.disponibleReproceso(), estado, detalle.ajuste());
    }

    private record Detalle(Ajuste ajuste, UUID confirmadoPor, Instant confirmadaEn, BigDecimal disponibleReproceso) {
    }

    private static Estado estado(DisposicionLote d, Ajuste ajuste) {
        if (ajuste != null) {
            return switch (ajuste.tipo()) {
                case ANULACION -> Estado.ANULADA;
                case CONCILIACION_SIN_SALIDA -> Estado.CONCILIADA_SIN_SALIDA;
                case CONCILIACION_CON_SALIDA -> Estado.CONCILIADA_CON_SALIDA;
            };
        }
        if (d.getClaveOperacion() == null) {
            if (d.getCantidad() == null || d.getCantidad().signum() <= 0) {
                return Estado.NO_VERIFICADA;
            }
            return requiereConciliacion(d) ? Estado.PENDIENTE_CONCILIACION : Estado.HISTORICA;
        }
        return switch (DecisionLote.valueOf(d.getDecision())) {
            case LIBERACION -> Estado.APLICADA;
            case REPROCESO -> Estado.AUTORIZADA;
            case DEVOLUCION, DESCARTE -> d.getMovimiento() == null ? Estado.PENDIENTE_EJECUCION : Estado.EJECUTADA;
        };
    }
}
