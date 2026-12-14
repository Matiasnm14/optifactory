-- Estas entradas permanecen en el saldo físico y en el historial.
CREATE VIEW entradas_recepcion_restringidas AS
SELECT m.articulo_id, m.almacen_id, m.lote_id, sum(m.cantidad) AS cantidad
FROM movimientos_inventario m
JOIN detalles_recepcion d ON d.id = m.detalle_recepcion_id
WHERE m.tipo IN ('ENTRADA', 'DEVOLUCION')
  AND d.condicion IS DISTINCT FROM 'CONFORME'
  AND m.cantidad > 0 AND m.cantidad < 'Infinity'::numeric
GROUP BY m.articulo_id, m.almacen_id, m.lote_id;

ALTER FUNCTION saldo_inventario_calidad(uuid, uuid, uuid, text, uuid, uuid, numeric)
    RENAME TO saldo_inventario_sin_restriccion_recepcion;

CREATE FUNCTION saldo_inventario_calidad(
    p_articulo uuid, p_almacen uuid, p_lote uuid, p_uso text, p_excluir_reserva uuid,
    p_bloqueo_exento uuid, p_cantidad_exenta numeric
) RETURNS TABLE (
    articulo_id uuid, almacen_id uuid, lote_id uuid, existentes numeric, reservadas numeric,
    bloqueadas numeric, bloqueo_global numeric, cruce numeric, existentes_global numeric,
    reservadas_global numeric, bloqueadas_global numeric, cruce_global numeric, reserva_sin_lote boolean
) LANGUAGE sql STABLE AS $$
    WITH recepciones_restringidas AS (
        SELECT q.* FROM entradas_recepcion_restringidas q
        WHERE (p_articulo IS NULL OR q.articulo_id = p_articulo)
          AND (p_almacen IS NULL OR q.almacen_id = p_almacen)
    )
    SELECT s.articulo_id, s.almacen_id, s.lote_id, s.existentes, s.reservadas,
           s.bloqueadas + coalesce(q.cantidad, 0), s.bloqueo_global, s.cruce, s.existentes_global,
           s.reservadas_global,
           s.bloqueadas_global + sum(coalesce(q.cantidad, 0)) OVER (PARTITION BY s.articulo_id, s.almacen_id),
           s.cruce_global, s.reserva_sin_lote
    FROM saldo_inventario_sin_restriccion_recepcion(
        p_articulo, p_almacen, p_lote, p_uso, p_excluir_reserva, p_bloqueo_exento, p_cantidad_exenta
    ) s
    LEFT JOIN recepciones_restringidas q ON q.articulo_id = s.articulo_id AND q.almacen_id = s.almacen_id
        AND q.lote_id IS NOT DISTINCT FROM s.lote_id;
$$;
