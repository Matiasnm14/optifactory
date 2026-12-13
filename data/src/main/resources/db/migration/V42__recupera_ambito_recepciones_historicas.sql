-- Solo se recupera el ámbito si todos los detalles tienen evidencia de la misma área.
WITH areas_detalles AS (
    SELECT d.recepcion_id,
           CASE WHEN l.articulo_id = d.articulo_id
                 AND NOT EXISTS (
                     SELECT 1 FROM movimientos_inventario m WHERE m.detalle_recepcion_id = d.id
                       AND (m.lote_id IS DISTINCT FROM d.lote_id OR m.articulo_id IS DISTINCT FROM d.articulo_id
                            OR m.operacion_orden_id IS NOT NULL OR m.intervencion_id IS NOT NULL)
                 )
                THEN coalesce(o.area_id, l.area_id) END AS area_id
    FROM detalles_recepcion d
    LEFT JOIN lotes l ON l.id = d.lote_id
    LEFT JOIN operaciones_orden op ON op.id = l.operacion_origen_id
    LEFT JOIN ordenes_produccion o ON o.id = op.orden_id
    JOIN recepciones r ON r.id = d.recepcion_id AND r.area_id IS NULL
), ambitos_confirmados AS (
    SELECT recepcion_id, min(area_id::text)::uuid AS area_id
    FROM areas_detalles
    GROUP BY recepcion_id
    HAVING count(area_id) = count(*) AND count(DISTINCT area_id) = 1
)
UPDATE recepciones r
SET area_id = a.area_id
FROM ambitos_confirmados a
WHERE r.id = a.recepcion_id AND r.area_id IS NULL;
