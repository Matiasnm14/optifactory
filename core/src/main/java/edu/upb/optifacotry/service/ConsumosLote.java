package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.ConsumoLoteResponseDto;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
class ConsumosLote {
    // UNION conserva una relación por lote y operación aunque se repita un paso de reproceso.
    private static final String OPERACIONES = """
            SELECT id AS lote_id, operacion_origen_id AS operacion_id FROM lotes WHERE operacion_origen_id IS NOT NULL
            UNION
            SELECT p.lote_id, paso.operacion_id
            FROM porciones_lote p JOIN pasos_porcion_lote paso ON paso.porcion_id = p.id
            """;

    private static final String CONSUMOS = """
            SELECT m.id, l.id AS lote, l.codigo, m.articulo_id, a.nombre, a.unidad,
                   o.id AS orden, o.codigo AS codigo_orden, op.id AS operacion, catalogo.nombre AS proceso,
                   CASE WHEN m.cantidad > 0 AND m.cantidad < 'Infinity' AND d.valida
                             AND m.articulo_id IS NOT NULL AND (l.articulo_id IS NULL OR l.articulo_id = m.articulo_id)
                             AND d.total BETWEEN 0 AND m.cantidad
                        THEN m.cantidad - d.total END AS neta
            FROM movimientos_inventario m
            JOIN operaciones_orden op ON op.id = m.operacion_orden_id
            JOIN ordenes_produccion o ON o.id = op.orden_id
            LEFT JOIN operaciones_producto catalogo ON catalogo.id = op.operacion_producto_id
            LEFT JOIN articulos a ON a.id = m.articulo_id
            LEFT JOIN lotes l ON l.id = m.lote_id
            LEFT JOIN operaciones_orden origen ON origen.id = l.operacion_origen_id
            LEFT JOIN ordenes_produccion productora ON productora.id = origen.orden_id
            CROSS JOIN LATERAL (
                SELECT coalesce(sum(r.cantidad), 0) AS total,
                       coalesce(bool_and(r.cantidad IS NOT NULL AND r.cantidad > 0
                           AND r.articulo_id IS NOT DISTINCT FROM m.articulo_id
                           AND r.lote_id IS NOT DISTINCT FROM m.lote_id
                           AND r.almacen_id IS NOT DISTINCT FROM m.almacen_id
                           AND (r.operacion_orden_id IS NULL OR r.operacion_orden_id = op.id)), true) AS valida
                FROM movimientos_inventario r WHERE r.movimiento_origen_id = m.id AND r.tipo = 'DEVOLUCION'
            ) d
            WHERE m.tipo = 'SALIDA' AND m.intervencion_id IS NULL AND m.movimiento_origen_id IS NULL
              AND m.detalle_recepcion_id IS NULL AND o.area_id IN (:areas)
              AND (l.id IS NULL OR (CASE WHEN l.operacion_origen_id IS NULL THEN l.area_id
                                         ELSE productora.area_id END) IN (:areas))
            """;

    private final NamedParameterJdbcTemplate jdbc;

    ConsumosLote(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<ConsumoLoteResponseDto> materiales(UUID lote, Set<UUID> areas) {
        return consultar(lote, areas, " AND op.id IN (SELECT operacion_id FROM operaciones WHERE lote_id = :lote)");
    }

    List<ConsumoLoteResponseDto> usos(UUID lote, Set<UUID> areas) {
        return consultar(lote, areas, " AND m.lote_id = :lote");
    }

    private List<ConsumoLoteResponseDto> consultar(UUID lote, Set<UUID> areas, String condicion) {
        String sql = "WITH operaciones AS (" + OPERACIONES + "), consumos AS (" + CONSUMOS + condicion
                + ") SELECT * FROM consumos WHERE neta IS DISTINCT FROM 0 ORDER BY orden, operacion, id";
        return jdbc.query(sql, Map.of("lote", lote, "areas", areas), (rs, i) -> new ConsumoLoteResponseDto(
                rs.getObject("id", UUID.class), rs.getObject("lote", UUID.class), rs.getString("codigo"),
                rs.getObject("articulo_id", UUID.class), rs.getString("nombre"), rs.getString("unidad"),
                rs.getObject("orden", UUID.class), rs.getString("codigo_orden"), rs.getObject("operacion", UUID.class),
                rs.getString("proceso"), rs.getBigDecimal("neta")));
    }

    List<Producto> productos(Set<UUID> operaciones, Set<UUID> areas) {
        if (operaciones.isEmpty()) return List.of();
        return jdbc.query("WITH operaciones AS (" + OPERACIONES + ") " + """
                SELECT l.id, l.codigo, o.id AS orden, o.codigo AS codigo_orden, enlace.operacion_id
                FROM operaciones enlace JOIN lotes l ON l.id = enlace.lote_id
                JOIN operaciones_orden op ON op.id = l.operacion_origen_id
                JOIN ordenes_produccion o ON o.id = op.orden_id
                WHERE enlace.operacion_id IN (:operaciones) AND o.area_id IN (:areas)
                ORDER BY l.codigo, l.id, enlace.operacion_id
                """, Map.of("operaciones", operaciones, "areas", areas), (rs, i) -> new Producto(
                rs.getObject("id", UUID.class), rs.getString("codigo"), rs.getObject("orden", UUID.class),
                rs.getString("codigo_orden"), rs.getObject("operacion_id", UUID.class)));
    }

    record Producto(UUID loteId, String codigo, UUID ordenId, String codigoOrden, UUID operacionId) {}
}
