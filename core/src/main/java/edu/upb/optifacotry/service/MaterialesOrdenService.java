package edu.upb.optifacotry.service;

import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

import static java.math.BigDecimal.ZERO;

@Service
public class MaterialesOrdenService {
    private final NamedParameterJdbcTemplate jdbc;
    private final PermisosService permisos;
    private final HorarioPlanta horario;

    public MaterialesOrdenService(NamedParameterJdbcTemplate jdbc, PermisosService permisos, HorarioPlanta horario) {
        this.jdbc = jdbc;
        this.horario = horario;
        this.permisos = permisos;
    }

    public record Opcion(UUID almacenId, String almacen, UUID loteId, String lote, BigDecimal disponible) {}
    public record Material(UUID articuloId, String codigo, String nombre, String unidad, BigDecimal requerida,
                           BigDecimal reservada, BigDecimal coberturaUtilizable, BigDecimal porLiberar,
                           LocalDate vigenciaRequerida, BigDecimal pendiente, BigDecimal disponible, BigDecimal faltante,
                           List<Opcion> opciones) {}
    record Demanda(UUID articulo, String codigo, String nombre, String unidad, BigDecimal requerida, BigDecimal reservada,
                   BigDecimal porLiberar, LocalDate vigencia) {
        BigDecimal coberturaUtilizable() {
            return reservada == null ? null : reservada.subtract(porLiberar);
        }

        BigDecimal pendiente() {
            return requerida == null || reservada == null ? null : requerida.subtract(coberturaUtilizable()).max(ZERO);
        }
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Material> consultar(UUID orden) {
        var areas = permisos.actorActual().areas();
        if (areas.isEmpty()) throw new ResourceNotFoundException(orden);
        var fines = jdbc.query("""
                SELECT fin_programado FROM ordenes_produccion WHERE id=:orden AND area_id IN (:areas)
                """, Map.of("orden", orden, "areas", areas), (r, i) -> r.getObject(1, OffsetDateTime.class));
        if (fines.isEmpty()) throw new ResourceNotFoundException(orden);
        var fin = fines.getFirst();
        return demandas(orden, fin == null ? null : fin.toInstant()).stream().map(d -> calcular(d, areas, false)).toList();
    }

    List<Material> paraProgramacion(UUID orden, Instant fin) {
        var areas = permisos.actorActual().areas();
        return demandas(orden, fin).stream().map(d -> calcular(d, areas, true)).toList();
    }

    List<Demanda> demandas(UUID orden, Instant fin) {
        var vigencia = horario.vigenciaParaReserva(fin);
        return jdbc.query("""
                WITH requeridos AS (
                    SELECT m.articulo_id,
                           CASE WHEN bool_and(coalesce(m.cantidad_por_unidad > 0 AND m.cantidad_por_unidad < 'Infinity'
                                  AND o.cantidad_objetivo > 0 AND o.cantidad_objetivo < 'Infinity', false))
                                THEN sum(m.cantidad_por_unidad * o.cantidad_objetivo) END requerida
                    FROM ordenes_produccion o
                    JOIN operaciones_producto p ON p.version_id=o.version_id OR (o.version_id IS NULL AND EXISTS (
                        SELECT FROM operaciones_orden oo WHERE oo.orden_id=o.id AND oo.operacion_producto_id=p.id))
                    JOIN materiales_requeridos m ON m.operacion_id=p.id
                    WHERE o.id=:orden GROUP BY m.articulo_id
                ), vigentes AS (
                    SELECT rm.articulo_id,
                           CASE WHEN bool_and(coalesce(rm.cantidad > 0 AND rm.cantidad < 'Infinity', false))
                                THEN sum(rm.cantidad) END reservada,
                           coalesce(sum(rm.cantidad) FILTER (WHERE l.vencimiento < :vigencia), 0) por_liberar
                    FROM reservas_materiales rm LEFT JOIN lotes l ON l.id=rm.lote_id
                    WHERE rm.orden_id=:orden
                      AND upper(btrim(coalesce(rm.estado,''))) NOT IN ('LIBERADA','CANCELADA','CONSUMIDA')
                    GROUP BY rm.articulo_id
                )
                SELECT a.id, a.codigo, a.nombre, a.unidad, r.requerida,
                       CASE WHEN v.articulo_id IS NULL THEN 0 ELSE v.reservada END reservada,
                       CASE WHEN v.articulo_id IS NULL THEN 0 WHEN v.reservada IS NOT NULL THEN v.por_liberar END por_liberar
                FROM requeridos r JOIN articulos a ON a.id=r.articulo_id
                LEFT JOIN vigentes v ON v.articulo_id=a.id ORDER BY a.nombre, a.id
                """, Map.of("orden", orden, "vigencia", vigencia), (r, i) -> new Demanda(r.getObject(1, UUID.class),
                r.getString(2), r.getString(3), r.getString(4), r.getBigDecimal(5), r.getBigDecimal(6),
                r.getBigDecimal(7), vigencia));
    }

    private Material calcular(Demanda d, Set<UUID> areas, boolean exigirSaldoRegistrado) {
        var saldos = saldos(d, areas);
        boolean saldoVerificado = saldos.verificado && (!exigirSaldoRegistrado || !saldos.porAlmacen.isEmpty());
        var disponible = saldoVerificado ? saldos.porAlmacen.values().stream().reduce(ZERO, BigDecimal::add) : null;
        var pendiente = d.pendiente();
        var faltante = exigirSaldoRegistrado && pendiente != null && pendiente.signum() == 0 ? ZERO
                : pendiente == null || disponible == null ? null : pendiente.subtract(disponible).max(ZERO);
        return new Material(d.articulo, d.codigo, d.nombre, d.unidad, d.requerida, d.reservada, d.coberturaUtilizable(),
                d.porLiberar, d.vigencia, d.pendiente(), disponible, faltante, saldos.opciones);
    }

    record Saldos(boolean verificado, Map<UUID, BigDecimal> porAlmacen, List<Opcion> opciones) {
        BigDecimal disponible(UUID almacen, UUID lote) {
            if (lote == null) return porAlmacen.getOrDefault(almacen, ZERO);
            return opciones.stream().filter(o -> almacen.equals(o.almacenId) && lote.equals(o.loteId))
                    .map(Opcion::disponible).findFirst().orElse(ZERO);
        }
    }

    private record Partida(Opcion opcion, BigDecimal global, BigDecimal sinAsignar) {}

    Saldos saldos(Demanda d, Set<UUID> areas) {
        var partidas = jdbc.query("""
                WITH saldos AS (
                    SELECT s.*, max(s.reservadas) FILTER (WHERE s.lote_id IS NULL)
                        OVER (PARTITION BY s.almacen_id) AS sin_asignar
                    FROM saldo_inventario_calidad(:articulo, NULL, NULL, 'RESERVA', NULL, NULL, 0) s
                )
                SELECT s.*, s.bloqueadas + s.bloqueo_global restringidas, al.nombre almacen, l.codigo lote,
                       CASE WHEN a.requiere_lote THEN coalesce(s.sin_asignar, 0) ELSE 0 END sin_lote
                FROM saldos s
                JOIN almacenes al ON al.id=s.almacen_id AND al.activo
                JOIN articulos a ON a.id=s.articulo_id AND a.activo
                LEFT JOIN lotes l ON l.id=s.lote_id
                LEFT JOIN operaciones_orden op ON op.id=l.operacion_origen_id
                LEFT JOIN ordenes_produccion origen ON origen.id=op.orden_id
                WHERE (NOT a.requiere_lote AND s.lote_id IS NULL)
                   OR (a.requiere_lote AND l.articulo_id=a.id
                       AND (l.vencimiento IS NULL OR l.vencimiento >= :vigencia)
                       AND (CASE WHEN l.operacion_origen_id IS NULL THEN l.area_id ELSE origen.area_id END) IN (:areas))
                ORDER BY al.nombre, al.id, l.codigo, l.id
                """, Map.of("articulo", d.articulo, "areas", areas, "vigencia", d.vigencia), (r, i) -> {
            var local = SaldoInventarioCalidad.calcular(r.getBigDecimal("existentes"), r.getBigDecimal("reservadas"),
                    r.getBigDecimal("restringidas"), r.getBigDecimal("cruce"));
            var global = SaldoInventarioCalidad.calcular(r.getBigDecimal("existentes_global"), r.getBigDecimal("reservadas_global"),
                    r.getBigDecimal("bloqueadas_global"), r.getBigDecimal("cruce_global"));
            var opcion = new Opcion(r.getObject("almacen_id", UUID.class), r.getString("almacen"),
                    r.getObject("lote_id", UUID.class), r.getString("lote"), local == null ? null : local.disponibles());
            return new Partida(opcion, global == null ? null : global.disponibles(), r.getBigDecimal("sin_lote"));
        });
        var grupos = new LinkedHashMap<UUID, List<Partida>>();
        for (var p : partidas) grupos.computeIfAbsent(p.opcion.almacenId, k -> new ArrayList<>()).add(p);
        var opciones = new ArrayList<Opcion>();
        var totales = new HashMap<UUID, BigDecimal>();
        boolean verificado = true;
        for (var grupo : grupos.values()) {
            var primera = grupo.getFirst();
            if (primera.global == null || grupo.stream().anyMatch(p -> p.opcion.disponible == null)) {
                verificado = false;
                continue;
            }
            // Un lote vencido no puede cubrir las reservas sin asignar. Descontarlas una vez
            // del conjunto elegible y aplicar el saldo global como segundo límite.
            var elegible = grupo.stream().map(p -> p.opcion.disponible).reduce(ZERO, BigDecimal::add);
            var limite = elegible.subtract(primera.sinAsignar).max(ZERO).min(primera.global);
            totales.put(primera.opcion.almacenId, limite);
            for (var p : grupo) {
                var o = p.opcion;
                var libre = o.disponible.min(limite);
                if (libre.signum() > 0) opciones.add(new Opcion(o.almacenId, o.almacen, o.loteId, o.lote, libre));
            }
        }
        return new Saldos(verificado, totales, opciones);
    }
}
