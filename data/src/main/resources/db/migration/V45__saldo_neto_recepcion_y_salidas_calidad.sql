-- El cruce se fija al bloquear. La parte retirada se acredita solo al ejecutar la disposición.
ALTER TABLE bloqueos_lote ADD COLUMN cantidad_recepcion numeric
    CHECK (cantidad_recepcion >= 0 AND cantidad_recepcion <= cantidad AND cantidad_recepcion < 'Infinity'::numeric);
ALTER TABLE disposiciones_lote ADD COLUMN cantidad_recepcion numeric
    CHECK (cantidad_recepcion IS NULL OR
           (cantidad_recepcion > 0 AND cantidad_recepcion <= cantidad AND cantidad_recepcion < 'Infinity'::numeric
            AND movimiento_id IS NOT NULL AND decision IN ('DESCARTE', 'DEVOLUCION')));

-- Una devolución puede conservar únicamente el vínculo con su salida.
-- El piso de cero se aplica por detalle para que una salida excesiva no compense otra entrega.
CREATE OR REPLACE VIEW entradas_recepcion_restringidas AS
WITH por_detalle AS (
    SELECT m.articulo_id, m.almacen_id, m.lote_id, d.id,
           greatest(sum(CASE WHEN m.tipo = 'SALIDA' THEN -m.cantidad ELSE m.cantidad END), 0) AS cantidad
    FROM movimientos_inventario m
    LEFT JOIN movimientos_inventario origen ON m.tipo = 'DEVOLUCION' AND origen.id = m.movimiento_origen_id
        AND origen.tipo = 'SALIDA' AND origen.articulo_id = m.articulo_id AND origen.almacen_id = m.almacen_id
        AND origen.lote_id IS NOT DISTINCT FROM m.lote_id
    JOIN detalles_recepcion d ON d.id = coalesce(m.detalle_recepcion_id, origen.detalle_recepcion_id)
    WHERE d.condicion IS DISTINCT FROM 'CONFORME'
      AND m.tipo IN ('ENTRADA', 'DEVOLUCION', 'SALIDA')
      AND m.cantidad > 0 AND m.cantidad < 'Infinity'::numeric
    GROUP BY m.articulo_id, m.almacen_id, m.lote_id, d.id
), cambios AS (
    SELECT articulo_id, almacen_id, lote_id, cantidad FROM por_detalle
    UNION ALL
    SELECT m.articulo_id, m.almacen_id, m.lote_id, -d.cantidad_recepcion
    FROM disposiciones_lote d JOIN movimientos_inventario m ON m.id = d.movimiento_id
    WHERE d.cantidad_recepcion IS NOT NULL AND m.tipo = 'SALIDA' AND m.detalle_recepcion_id IS NULL
)
SELECT articulo_id, almacen_id, lote_id, sum(cantidad) AS cantidad
FROM cambios GROUP BY articulo_id, almacen_id, lote_id HAVING sum(cantidad) > 0;

-- En bloqueos anteriores solo se reconoce la intersección inevitable por saldo físico.
-- No se atribuyen al material recibido reservas, reprocesos ni decisiones sin conciliar.
CREATE VIEW cruces_recepcion_calidad AS
SELECT b.id, b.articulo_id, b.almacen_id, b.lote_id, b.usos, b.pendiente_ejecucion,
       least(q.cantidad, greatest(b.vigente - b.reproceso - b.pendiente_conciliacion, 0),
             greatest(coalesce(original.cantidad_recepcion - ejecutada.cantidad,
                               b.vigente + q.cantidad - fisico.cantidad), 0)) AS cantidad
FROM saldos_bloqueo_lote b
JOIN bloqueos_lote original ON original.id = b.id
JOIN entradas_recepcion_restringidas q ON q.articulo_id = b.articulo_id AND q.almacen_id = b.almacen_id AND q.lote_id = b.lote_id
CROSS JOIN LATERAL (
    SELECT coalesce(sum(d.cantidad_recepcion), 0) AS cantidad FROM disposiciones_lote d WHERE d.bloqueo_id = b.id
) ejecutada
CROSS JOIN LATERAL (
    SELECT sum(CASE WHEN m.tipo = 'SALIDA' THEN -m.cantidad ELSE m.cantidad END) AS cantidad
    FROM movimientos_inventario m WHERE original.cantidad_recepcion IS NULL
      AND m.articulo_id = b.articulo_id AND m.almacen_id = b.almacen_id AND m.lote_id = b.lote_id
) fisico
WHERE b.reserva_id IS NULL AND b.vigente > 0;

UPDATE bloqueos_lote b SET cantidad_recepcion = c.cantidad FROM cruces_recepcion_calidad c WHERE c.id = b.id;

-- Se conserva el cálculo de V35, incluidos el cruce con reservas, el alcance global
-- y la exención exclusiva del bloqueo ejecutado. Solo se agrega el remanente sin cruce.
CREATE OR REPLACE FUNCTION saldo_inventario_calidad(
    p_articulo uuid, p_almacen uuid, p_lote uuid, p_uso text, p_excluir_reserva uuid,
    p_bloqueo_exento uuid, p_cantidad_exenta numeric
) RETURNS TABLE (
    articulo_id uuid, almacen_id uuid, lote_id uuid, existentes numeric, reservadas numeric,
    bloqueadas numeric, bloqueo_global numeric, cruce numeric, existentes_global numeric,
    reservadas_global numeric, bloqueadas_global numeric, cruce_global numeric, reserva_sin_lote boolean
) LANGUAGE sql STABLE AS $$
    WITH cruces AS (
        SELECT c.articulo_id, c.almacen_id, c.lote_id,
               sum(cantidad_restringida_calidad(c.usos, p_uso, c.cantidad, c.pendiente_ejecucion)) AS cantidad
        FROM cruces_recepcion_calidad c
        WHERE (p_articulo IS NULL OR c.articulo_id = p_articulo)
          AND (p_almacen IS NULL OR c.almacen_id = p_almacen)
        GROUP BY c.articulo_id, c.almacen_id, c.lote_id
    ), adicionales AS (
        SELECT q.articulo_id, q.almacen_id, q.lote_id, greatest(q.cantidad - coalesce(c.cantidad, 0), 0) AS cantidad
        FROM entradas_recepcion_restringidas q LEFT JOIN cruces c USING (articulo_id, almacen_id, lote_id)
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
    LEFT JOIN adicionales q ON q.articulo_id = s.articulo_id AND q.almacen_id = s.almacen_id
        AND q.lote_id IS NOT DISTINCT FROM s.lote_id;
$$;
