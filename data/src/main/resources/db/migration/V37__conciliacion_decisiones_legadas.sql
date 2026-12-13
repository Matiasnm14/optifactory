CREATE INDEX idx_lote_operacion_origen ON lotes (operacion_origen_id) WHERE operacion_origen_id IS NOT NULL;
CREATE INDEX idx_movimiento_lote ON movimientos_inventario (lote_id) WHERE lote_id IS NOT NULL;

CREATE OR REPLACE VIEW saldos_bloqueo_lote AS
SELECT b.id, l.articulo_id, b.lote_id, b.almacen_id, b.reserva_id,
       string_to_array(upper(regexp_replace(b.usos_restringidos, '[[:space:]]+', '', 'g')), ',') AS usos,
       CASE WHEN b.cantidad >= 0 AND b.cantidad < 'Infinity'::numeric
            THEN greatest(b.cantidad - coalesce(d.decidida, 0), 0) END AS pendiente,
       coalesce(r.disponible, 0) AS reproceso,
       coalesce(d.pendiente_ejecucion, 0) AS pendiente_ejecucion,
       coalesce(r.disponible, 0) + coalesce(d.pendiente_ejecucion, 0)
           + coalesce(d.salidas_historicas, 0) AS cantidad_asignada,
       CASE WHEN b.cantidad >= 0 AND b.cantidad < 'Infinity'::numeric
            THEN greatest(b.cantidad - coalesce(d.liberada, 0) - coalesce(d.ejecutada, 0) - coalesce(r.consumida, 0), 0)
       END AS vigente,
       coalesce(d.pendiente_conciliacion, 0) AS pendiente_conciliacion
FROM bloqueos_lote b
JOIN lotes l ON l.id = b.lote_id
LEFT JOIN LATERAL (
    SELECT sum(cantidad) FILTER (WHERE reproceso_origen_id IS NULL) AS decidida,
           sum(cantidad) FILTER (WHERE decision = 'LIBERACION') AS liberada,
           sum(cantidad) FILTER (WHERE movimiento_id IS NOT NULL AND
               (decision IN ('DEVOLUCION', 'DESCARTE') OR ajuste = 'CONCILIACION_CON_SALIDA')) AS ejecutada,
           sum(cantidad) FILTER (WHERE decision IN ('DEVOLUCION', 'DESCARTE')
               AND clave_operacion IS NOT NULL AND movimiento_id IS NULL) AS pendiente_ejecucion,
           sum(cantidad) FILTER (WHERE decision IN ('DEVOLUCION', 'DESCARTE')
               AND clave_operacion IS NULL AND ajuste IS NULL) AS salidas_historicas,
           sum(cantidad) FILTER (WHERE decision IS DISTINCT FROM 'LIBERACION'
               AND clave_operacion IS NULL AND ajuste IS NULL) AS pendiente_conciliacion
    FROM (
        SELECT d.cantidad, d.reproceso_origen_id, d.movimiento_id, d.clave_operacion,
               upper(btrim(d.decision)) AS decision, a.tipo AS ajuste
        FROM disposiciones_lote d
        LEFT JOIN ajustes_disposiciones_lote a ON a.disposicion_id = d.id
        WHERE d.bloqueo_id = b.id AND d.cantidad > 0 AND d.cantidad < 'Infinity'::numeric
          AND (a.tipo IS NULL OR a.tipo = 'CONCILIACION_CON_SALIDA')
    ) decisiones
) d ON true
LEFT JOIN LATERAL (
    SELECT sum(consumida) AS consumida, sum(disponible) AS disponible
    FROM saldos_reproceso_lote WHERE bloqueo_id = b.id
) r ON true;
