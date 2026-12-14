-- El cruce se fija al bloquear. La parte retirada se acredita solo al ejecutar la disposición.
ALTER TABLE bloqueos_lote ADD COLUMN cantidad_recepcion numeric
    CHECK (cantidad_recepcion >= 0 AND cantidad_recepcion <= cantidad AND cantidad_recepcion < 'Infinity'::numeric);
ALTER TABLE bloqueos_lote ADD COLUMN almacen_cruce_recepcion_id uuid REFERENCES almacenes (id)
    CHECK (almacen_cruce_recepcion_id IS NULL OR almacen_id IS NULL);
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

-- Un bloqueo global solo puede acreditar recepción si todo el historial físico ubica el lote
-- en el mismo almacén. El dato se guarda aparte para conservar el alcance del bloqueo.
CREATE VIEW ubicaciones_historicas_recepcion AS
SELECT m.articulo_id, m.lote_id,
       CASE WHEN count(DISTINCT m.almacen_id) = 1 AND bool_and(m.almacen_id IS NOT NULL)
            THEN min(m.almacen_id::text)::uuid END AS almacen_id
FROM movimientos_inventario m
WHERE EXISTS (
    SELECT 1 FROM bloqueos_lote b WHERE b.lote_id = m.lote_id AND b.almacen_id IS NULL
)
GROUP BY m.articulo_id, m.lote_id;

CREATE VIEW bloqueos_recepcion_ubicados AS
SELECT b.*, original.bloqueado_en, original.cantidad_recepcion,
       coalesce(b.almacen_id, original.almacen_cruce_recepcion_id, h.almacen_id) AS almacen_atribuido,
       CASE WHEN b.reserva_id IS NULL THEN greatest(b.vigente - b.reproceso - b.pendiente_conciliacion, 0)
            ELSE 0 END AS elegible
FROM saldos_bloqueo_lote b
JOIN bloqueos_lote original ON original.id = b.id
LEFT JOIN ubicaciones_historicas_recepcion h ON b.almacen_id IS NULL
    AND h.articulo_id = b.articulo_id AND h.lote_id = b.lote_id
WHERE b.vigente > 0;

-- Los bloqueos más antiguos ocupan primero el saldo libre, como en el alta.
-- Se reparte solo el cruce inevitable del lote, empezando por los más recientes.
CREATE VIEW cruces_recepcion_calidad AS
WITH bloqueos AS (
    SELECT b.id, b.articulo_id, b.almacen_atribuido AS almacen_id, b.lote_id, b.usos, b.pendiente_ejecucion,
           b.vigente, b.reserva_id, b.bloqueado_en, q.cantidad AS retenida, b.elegible,
           b.almacen_id IS NULL AS global,
           CASE WHEN b.cantidad_recepcion IS NOT NULL THEN b.cantidad_recepcion - coalesce((
               SELECT sum(d.cantidad_recepcion) FROM disposiciones_lote d WHERE d.bloqueo_id = b.id
           ), 0) END AS fijada
    FROM bloqueos_recepcion_ubicados b
    JOIN entradas_recepcion_restringidas q ON q.articulo_id = b.articulo_id
        AND q.almacen_id = b.almacen_atribuido AND q.lote_id = b.lote_id
), reparto AS (
    SELECT b.*, sum(vigente) OVER partida AS bloqueada,
           coalesce(sum(vigente) FILTER (WHERE NOT global) OVER partida, 0) AS bloqueada_local,
           sum(least(elegible, greatest(fijada, 0))) FILTER (WHERE fijada IS NOT NULL)
               OVER partida AS ya_atribuida,
           sum(least(elegible, greatest(fijada, 0))) FILTER (WHERE NOT global AND fijada IS NOT NULL)
               OVER partida AS ya_atribuida_local,
           sum(elegible) FILTER (WHERE NOT global AND fijada IS NULL) OVER partida AS elegible_local,
           coalesce(sum(elegible) FILTER (WHERE fijada IS NULL) OVER (
               PARTITION BY articulo_id, almacen_id, lote_id, global
               ORDER BY bloqueado_en DESC NULLS LAST, id DESC ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING
           ), 0) AS posteriores
    FROM bloqueos b
    WINDOW partida AS (PARTITION BY articulo_id, almacen_id, lote_id)
)
SELECT b.id, b.articulo_id, b.almacen_id, b.lote_id, b.usos, b.pendiente_ejecucion,
       CASE WHEN b.fijada IS NOT NULL THEN least(b.retenida, b.elegible, greatest(b.fijada, 0))
            ELSE least(b.elegible, greatest((CASE WHEN b.global THEN
                b.retenida - greatest(fisico.cantidad - b.bloqueada, 0)
                    - coalesce(b.ya_atribuida, 0) - reparto_local.cantidad
                ELSE reparto_local.cantidad END) - b.posteriores, 0))
       END AS cantidad
FROM reparto b
CROSS JOIN LATERAL (
    SELECT sum(CASE WHEN m.tipo = 'SALIDA' THEN -m.cantidad ELSE m.cantidad END) AS cantidad
    FROM movimientos_inventario m WHERE b.fijada IS NULL
      AND m.articulo_id = b.articulo_id AND m.almacen_id = b.almacen_id AND m.lote_id = b.lote_id
) fisico
CROSS JOIN LATERAL (
    -- Los bloqueos con almacén conservan su cruce previo. Los globales solo reciben el remanente.
    SELECT least(coalesce(b.elegible_local, 0),
                 greatest(b.retenida - greatest(fisico.cantidad - b.bloqueada_local, 0)
                     - coalesce(b.ya_atribuida_local, 0), 0),
                 greatest(b.retenida - coalesce(b.ya_atribuida, 0), 0)) AS cantidad
) reparto_local
WHERE b.reserva_id IS NULL;

UPDATE bloqueos_lote b
SET cantidad_recepcion = c.cantidad,
    almacen_cruce_recepcion_id = CASE WHEN b.almacen_id IS NULL THEN c.almacen_id END
FROM cruces_recepcion_calidad c WHERE c.id = b.id;

-- Se conserva el cálculo de V35, incluidos el cruce con reservas, el alcance global
-- y la exención exclusiva del bloqueo ejecutado. Solo se agrega el remanente sin cruce.
DROP FUNCTION saldo_inventario_calidad(uuid, uuid, uuid, text, uuid, uuid, numeric);
CREATE FUNCTION saldo_inventario_calidad(
    p_articulo uuid, p_almacen uuid, p_lote uuid, p_uso text, p_excluir_reserva uuid,
    p_bloqueo_exento uuid, p_cantidad_exenta numeric
) RETURNS TABLE (
    articulo_id uuid, almacen_id uuid, lote_id uuid, existentes numeric, reservadas numeric,
    bloqueadas numeric, bloqueo_global numeric, cruce numeric, existentes_global numeric,
    reservadas_global numeric, bloqueadas_global numeric, cruce_global numeric, reserva_sin_lote boolean,
    cruce_recepcion_incierto boolean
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
    ), ambiguos AS (
        SELECT DISTINCT b.articulo_id, b.lote_id
        FROM bloqueos_recepcion_ubicados b
        WHERE b.almacen_atribuido IS NULL AND b.elegible > 0
          AND (p_articulo IS NULL OR b.articulo_id = p_articulo)
          AND cantidad_restringida_calidad(b.usos, p_uso, b.vigente, b.cantidad_asignada) > 0
          AND EXISTS (SELECT 1 FROM entradas_recepcion_restringidas q
                      WHERE q.articulo_id = b.articulo_id AND q.lote_id = b.lote_id)
    )
    SELECT s.articulo_id, s.almacen_id, s.lote_id, s.existentes, s.reservadas,
           s.bloqueadas + coalesce(q.cantidad, 0), s.bloqueo_global, s.cruce, s.existentes_global,
           s.reservadas_global,
           s.bloqueadas_global + sum(CASE WHEN a.lote_id IS NOT NULL AND s.bloqueo_global > 0 THEN
               -- La incertidumbre de un lote no consume existencias de otro lote.
               least(coalesce(q.cantidad, 0), greatest(s.existentes - s.bloqueadas - s.bloqueo_global, 0))
               ELSE coalesce(q.cantidad, 0) END) OVER (PARTITION BY s.articulo_id, s.almacen_id),
           s.cruce_global, s.reserva_sin_lote, a.lote_id IS NOT NULL AND coalesce(s.bloqueo_global > 0, false)
    FROM saldo_inventario_sin_restriccion_recepcion(
        p_articulo, p_almacen, p_lote, p_uso, p_excluir_reserva, p_bloqueo_exento, p_cantidad_exenta
    ) s
    LEFT JOIN adicionales q ON q.articulo_id = s.articulo_id AND q.almacen_id = s.almacen_id
        AND q.lote_id IS NOT DISTINCT FROM s.lote_id
    LEFT JOIN ambiguos a ON a.articulo_id = s.articulo_id AND a.lote_id = s.lote_id;
$$;
