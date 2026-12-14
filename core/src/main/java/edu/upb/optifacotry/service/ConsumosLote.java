package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.ConsumoLoteResponseDto;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
class ConsumosLote {
    // UNION conserva una relación por lote y operación aunque se repita un paso de reproceso.
    private static final String POR_LOTE = """
            SELECT id AS lote_id, operacion_origen_id AS operacion_id FROM lotes
            WHERE id = :lote AND operacion_origen_id IS NOT NULL
            UNION
            SELECT p.lote_id, paso.operacion_id
            FROM porciones_lote p JOIN pasos_porcion_lote paso ON paso.porcion_id = p.id
            WHERE p.lote_id = :lote
            """;

    private static final String POR_OPERACION = """
            SELECT id AS lote_id, operacion_origen_id AS operacion_id FROM lotes
            WHERE operacion_origen_id IN (:operaciones)
            UNION
            SELECT p.lote_id, paso.operacion_id
            FROM pasos_porcion_lote paso JOIN porciones_lote p ON p.id = paso.porcion_id
            WHERE paso.operacion_id IN (:operaciones)
            """;

    private static final String CONSUMOS = """
            SELECT m.id, l.id AS lote, l.codigo, m.articulo_id, a.nombre, a.unidad,
                   o.area_id IN (:areas) AND (l.id IS NULL OR
                       (CASE WHEN l.operacion_origen_id IS NULL THEN l.area_id ELSE productora.area_id END)
                       IN (:areas)) AS visible,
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
              AND m.detalle_recepcion_id IS NULL
            """;

    private final NamedParameterJdbcTemplate jdbc;

    ConsumosLote(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    record Resultado(List<ConsumoLoteResponseDto> visibles, int sinArea, int ocultos, Set<UUID> operaciones) {
        boolean vacio() {
            return visibles.isEmpty() && sinArea == 0 && ocultos == 0;
        }
    }

    Resultado materiales(UUID lote, Set<UUID> areas) {
        return consultar(lote, areas, " AND op.id IN (SELECT operacion_id FROM (" + POR_LOTE + ") enlaces)");
    }

    Resultado usos(UUID lote, Set<UUID> areas) {
        return consultar(lote, areas, " AND m.lote_id = :lote");
    }

    private Resultado consultar(UUID lote, Set<UUID> areas, String condicion) {
        String sql = "SELECT * FROM (" + CONSUMOS + condicion
                + ") consumos WHERE neta IS DISTINCT FROM 0 ORDER BY orden, operacion, id";
        return jdbc.query(sql, Map.of("lote", lote, "areas", areas), rs -> {
            var visibles = new ArrayList<ConsumoLoteResponseDto>();
            var operaciones = new HashSet<UUID>();
            int sinArea = 0, ocultos = 0;
            while (rs.next()) {
                var operacion = rs.getObject("operacion", UUID.class);
                var neta = rs.getBigDecimal("neta");
                if (neta != null) operaciones.add(operacion);
                // Conservar la operación internamente para contar productos, nunca exponer la fila sin permiso.
                if (!rs.getBoolean("visible")) {
                    if (rs.wasNull()) sinArea++;
                    else ocultos++;
                    continue;
                }
                visibles.add(new ConsumoLoteResponseDto(rs.getObject("id", UUID.class), rs.getObject("lote", UUID.class),
                        rs.getString("codigo"), rs.getObject("articulo_id", UUID.class), rs.getString("nombre"),
                        rs.getString("unidad"), rs.getObject("orden", UUID.class), rs.getString("codigo_orden"),
                        operacion, rs.getString("proceso"), neta));
            }
            return new Resultado(visibles, sinArea, ocultos, operaciones);
        });
    }

    List<Producto> productos(Set<UUID> operaciones, Set<UUID> areas) {
        if (operaciones.isEmpty()) return List.of();
        return jdbc.query("WITH operaciones AS (" + POR_OPERACION + ") " + """
                SELECT l.id, l.codigo, o.id AS orden, o.codigo AS codigo_orden, enlace.operacion_id,
                       o.area_id IN (:areas) AND consumidora.area_id IN (:areas) AS visible
                FROM operaciones enlace JOIN lotes l ON l.id = enlace.lote_id
                JOIN operaciones_orden uso ON uso.id = enlace.operacion_id
                JOIN ordenes_produccion consumidora ON consumidora.id = uso.orden_id
                JOIN operaciones_orden op ON op.id = l.operacion_origen_id
                JOIN ordenes_produccion o ON o.id = op.orden_id
                ORDER BY l.codigo, l.id, enlace.operacion_id
                """, Map.of("operaciones", operaciones, "areas", areas), (rs, i) -> new Producto(
                rs.getObject("id", UUID.class), rs.getString("codigo"), rs.getObject("orden", UUID.class),
                rs.getString("codigo_orden"), rs.getObject("operacion_id", UUID.class), rs.getBoolean("visible")));
    }

    record Producto(UUID loteId, String codigo, UUID ordenId, String codigoOrden, UUID operacionId, boolean visible) {}
}
