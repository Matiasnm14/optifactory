package edu.upb.optifacotry.service;

import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

import static java.math.BigDecimal.ZERO;

@Service
public class MaterialesOrdenService {
    private final NamedParameterJdbcTemplate jdbc;
    private final PermisosService permisos;

    public MaterialesOrdenService(NamedParameterJdbcTemplate jdbc, PermisosService permisos) {
        this.jdbc = jdbc;
        this.permisos = permisos;
    }

    public record Opcion(UUID almacenId, String almacen, UUID loteId, String lote, BigDecimal disponible) {}
    public record Material(UUID articuloId, String codigo, String nombre, String unidad, BigDecimal requerida,
                           BigDecimal reservada, BigDecimal pendiente, BigDecimal disponible, BigDecimal faltante,
                           List<Opcion> opciones) {}
    record Demanda(UUID articulo, String codigo, String nombre, String unidad, BigDecimal requerida, BigDecimal reservada) {
        BigDecimal pendiente() {
            return requerida == null || reservada == null ? null : requerida.subtract(reservada).max(ZERO);
        }
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Material> consultar(UUID orden) {
        var areas = permisos.actorActual().areas();
        if (areas.isEmpty() || !Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT FROM ordenes_produccion WHERE id=:orden AND area_id IN (:areas))
                """, Map.of("orden", orden, "areas", areas), Boolean.class))) {
            throw new ResourceNotFoundException(orden);
        }
        return demandas(orden).stream().map(d -> calcular(d, areas)).toList();
    }

    List<Demanda> demandas(UUID orden) {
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
                    SELECT articulo_id, CASE WHEN bool_and(coalesce(cantidad > 0 AND cantidad < 'Infinity', false))
                                             THEN sum(cantidad) END reservada
                    FROM reservas_materiales WHERE orden_id=:orden
                      AND upper(btrim(coalesce(estado,''))) NOT IN ('LIBERADA','CANCELADA','CONSUMIDA')
                    GROUP BY articulo_id
                )
                SELECT a.id, a.codigo, a.nombre, a.unidad, r.requerida,
                       CASE WHEN v.articulo_id IS NULL THEN 0 ELSE v.reservada END reservada
                FROM requeridos r JOIN articulos a ON a.id=r.articulo_id
                LEFT JOIN vigentes v ON v.articulo_id=a.id ORDER BY a.nombre, a.id
                """, Map.of("orden", orden), (r, i) -> new Demanda(r.getObject(1, UUID.class), r.getString(2),
                r.getString(3), r.getString(4), r.getBigDecimal(5), r.getBigDecimal(6)));
    }

    Material calcular(Demanda d, Set<UUID> areas) {
        var opciones = new ArrayList<Opcion>();
        var totales = new HashMap<UUID, BigDecimal>();
        jdbc.query("""
                SELECT s.*, s.bloqueadas + s.bloqueo_global restringidas, al.nombre almacen, l.codigo lote
                FROM saldo_inventario_calidad(:articulo, NULL, NULL, 'RESERVA', NULL, NULL, 0) s
                JOIN almacenes al ON al.id=s.almacen_id AND al.activo
                JOIN articulos a ON a.id=s.articulo_id AND a.activo
                LEFT JOIN lotes l ON l.id=s.lote_id
                LEFT JOIN operaciones_orden op ON op.id=l.operacion_origen_id
                LEFT JOIN ordenes_produccion origen ON origen.id=op.orden_id
                WHERE (NOT a.requiere_lote AND s.lote_id IS NULL)
                   OR (a.requiere_lote AND l.articulo_id=a.id AND
                       (CASE WHEN l.operacion_origen_id IS NULL THEN l.area_id ELSE origen.area_id END) IN (:areas))
                ORDER BY al.nombre, al.id, l.codigo, l.id
                """, Map.of("articulo", d.articulo, "areas", areas), r -> {
            var local = SaldoInventarioCalidad.calcular(r.getBigDecimal("existentes"), r.getBigDecimal("reservadas"),
                    r.getBigDecimal("restringidas"), r.getBigDecimal("cruce"));
            var global = SaldoInventarioCalidad.calcular(r.getBigDecimal("existentes_global"), r.getBigDecimal("reservadas_global"),
                    r.getBigDecimal("bloqueadas_global"), r.getBigDecimal("cruce_global"));
            if (local == null || global == null) return;
            var libre = local.disponibles().min(global.disponibles());
            if (libre.signum() <= 0) return;
            UUID almacen = r.getObject("almacen_id", UUID.class);
            opciones.add(new Opcion(almacen, r.getString("almacen"), r.getObject("lote_id", UUID.class),
                    r.getString("lote"), libre));
            // Las reservas sin lote reducen el total del almacén una sola vez.
            totales.merge(almacen, libre, (previo, actual) -> previo.add(actual).min(global.disponibles()));
        });
        var disponible = totales.values().stream().reduce(ZERO, BigDecimal::add);
        return new Material(d.articulo, d.codigo, d.nombre, d.unidad, d.requerida, d.reservada, d.pendiente(),
                disponible, d.pendiente() == null ? null : d.pendiente().subtract(disponible).max(ZERO), opciones);
    }
}
