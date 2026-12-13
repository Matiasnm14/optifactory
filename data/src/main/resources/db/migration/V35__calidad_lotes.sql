ALTER TABLE lotes ADD COLUMN area_id uuid REFERENCES areas (id);
ALTER TABLE lotes ADD CONSTRAINT ck_lote_area_origen CHECK (area_id IS NULL OR operacion_origen_id IS NULL);

ALTER TABLE bloqueos_lote
    ADD COLUMN clave_operacion uuid UNIQUE,
    ADD COLUMN reserva_id uuid REFERENCES reservas_materiales (id),
    ADD CONSTRAINT ck_bloqueo_lote_comando CHECK (clave_operacion IS NULL OR
        (lote_id IS NOT NULL AND almacen_id IS NOT NULL AND cantidad IS NOT NULL AND cantidad > 0
         AND cantidad < 'Infinity'::numeric AND responsable_id IS NOT NULL AND bloqueado_en IS NOT NULL));
CREATE INDEX idx_bloqueo_lote_almacen ON bloqueos_lote (lote_id, almacen_id);
CREATE INDEX idx_bloqueo_reserva ON bloqueos_lote (reserva_id) WHERE reserva_id IS NOT NULL;

ALTER TABLE disposiciones_lote
    ADD COLUMN clave_operacion uuid UNIQUE,
    ADD COLUMN reproceso_origen_id uuid,
    ADD COLUMN operacion_orden_id uuid REFERENCES operaciones_orden (id),
    ADD COLUMN movimiento_id uuid UNIQUE REFERENCES movimientos_inventario (id),
    ADD CONSTRAINT uq_disposicion_bloqueo UNIQUE (id, bloqueo_id),
    ADD CONSTRAINT fk_disposicion_reproceso_bloqueo FOREIGN KEY (reproceso_origen_id, bloqueo_id)
        REFERENCES disposiciones_lote (id, bloqueo_id),
    ADD CONSTRAINT ck_disposicion_lote_comando CHECK (clave_operacion IS NULL OR
        (bloqueo_id IS NOT NULL AND cantidad IS NOT NULL AND cantidad > 0 AND cantidad < 'Infinity'::numeric
         AND responsable_id IS NOT NULL AND decidida_en IS NOT NULL AND decision IS NOT NULL
         AND decision IN ('LIBERACION', 'REPROCESO', 'DEVOLUCION', 'DESCARTE')
         AND (decision = 'REPROCESO') = (operacion_orden_id IS NOT NULL)
         AND (decision <> 'REPROCESO' OR reproceso_origen_id IS NULL)
         AND (movimiento_id IS NULL OR decision IN ('DEVOLUCION', 'DESCARTE'))));
CREATE INDEX idx_disposicion_bloqueo ON disposiciones_lote (bloqueo_id);
CREATE INDEX idx_disposicion_reproceso ON disposiciones_lote (reproceso_origen_id) WHERE reproceso_origen_id IS NOT NULL;

ALTER TABLE movimientos_inventario
    ADD COLUMN reproceso_id uuid REFERENCES disposiciones_lote (id);
CREATE INDEX idx_movimiento_reproceso ON movimientos_inventario (reproceso_id) WHERE reproceso_id IS NOT NULL;

CREATE VIEW saldos_reproceso_lote AS
SELECT d.id, d.bloqueo_id,
       coalesce(m.consumida, 0) AS consumida,
       greatest(d.cantidad - coalesce(m.consumida, 0) - coalesce(h.decidida, 0), 0) AS disponible
FROM disposiciones_lote d
LEFT JOIN LATERAL (
    SELECT sum(CASE WHEN tipo = 'SALIDA' THEN cantidad ELSE -cantidad END) AS consumida
    FROM movimientos_inventario WHERE reproceso_id = d.id AND tipo IN ('SALIDA', 'DEVOLUCION')
) m ON true
LEFT JOIN LATERAL (
    SELECT sum(cantidad) AS decidida
    FROM disposiciones_lote WHERE reproceso_origen_id = d.id AND cantidad > 0 AND cantidad < 'Infinity'::numeric
) h ON true
WHERE d.decision = 'REPROCESO' AND d.clave_operacion IS NOT NULL;

CREATE VIEW saldos_bloqueo_lote AS
SELECT b.id, l.articulo_id, b.lote_id, b.almacen_id, b.reserva_id,
       string_to_array(upper(regexp_replace(b.usos_restringidos, '[[:space:]]+', '', 'g')), ',') AS usos,
       CASE WHEN b.cantidad >= 0 AND b.cantidad < 'Infinity'::numeric
            THEN greatest(b.cantidad - coalesce(d.decidida, 0), 0) END AS pendiente,
       coalesce(r.disponible, 0) AS reproceso,
       coalesce(d.pendiente_ejecucion, 0) AS pendiente_ejecucion,
       coalesce(r.disponible, 0) + coalesce(d.pendiente_ejecucion, 0) AS cantidad_asignada,
       CASE WHEN b.cantidad >= 0 AND b.cantidad < 'Infinity'::numeric
            THEN greatest(b.cantidad - coalesce(d.liberada, 0) - coalesce(d.ejecutada, 0) - coalesce(r.consumida, 0), 0)
       END AS vigente
FROM bloqueos_lote b
JOIN lotes l ON l.id = b.lote_id
LEFT JOIN LATERAL (
    SELECT sum(cantidad) FILTER (WHERE reproceso_origen_id IS NULL) AS decidida,
           sum(cantidad) FILTER (WHERE upper(btrim(decision)) = 'LIBERACION') AS liberada,
           sum(cantidad) FILTER (WHERE decision IN ('DEVOLUCION', 'DESCARTE') AND movimiento_id IS NOT NULL) AS ejecutada,
           sum(cantidad) FILTER (WHERE decision IN ('DEVOLUCION', 'DESCARTE') AND movimiento_id IS NULL) AS pendiente_ejecucion
    FROM disposiciones_lote WHERE bloqueo_id = b.id AND cantidad > 0 AND cantidad < 'Infinity'::numeric
) d ON true
LEFT JOIN LATERAL (
    SELECT sum(consumida) AS consumida, sum(disponible) AS disponible
    FROM saldos_reproceso_lote WHERE bloqueo_id = b.id
) r ON true;

CREATE FUNCTION cantidad_restringida_calidad(usos text[], uso text, vigente numeric, asignada numeric)
RETURNS numeric LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE WHEN vigente IS NULL THEN NULL
                WHEN uso = 'CALIDAD' OR usos IS NULL OR cardinality(usos) = 0
                  OR NOT (usos <@ ARRAY['RESERVA', 'CONSUMO_PRODUCCION', 'CONSUMO_MANTENIMIENTO', 'SALIDA_GENERAL'])
                  OR uso = ANY(usos)
                THEN vigente
                ELSE least(vigente, asignada) END;
$$;

CREATE FUNCTION saldo_inventario_calidad(
    p_articulo uuid, p_almacen uuid, p_lote uuid, p_uso text, p_excluir_reserva uuid,
    p_bloqueo_exento uuid, p_cantidad_exenta numeric
) RETURNS TABLE (
    articulo_id uuid, almacen_id uuid, lote_id uuid, existentes numeric, reservadas numeric,
    bloqueadas numeric, bloqueo_global numeric, cruce numeric, existentes_global numeric,
    reservadas_global numeric, bloqueadas_global numeric, cruce_global numeric, reserva_sin_lote boolean
) LANGUAGE sql STABLE AS $$
WITH claves AS (
    SELECT m.articulo_id, m.almacen_id FROM movimientos_inventario m WHERE m.lote_id = p_lote
    UNION SELECT r.articulo_id, r.almacen_id FROM reservas_materiales r WHERE r.lote_id = p_lote
    UNION SELECT l.articulo_id, b.almacen_id FROM bloqueos_lote b JOIN lotes l ON l.id = b.lote_id
          WHERE b.lote_id = p_lote AND b.almacen_id IS NOT NULL
), movimientos AS (
    SELECT m.articulo_id, m.almacen_id, m.lote_id,
        CASE WHEN bool_or(m.cantidad IS NULL OR m.cantidad <= 0 OR m.cantidad >= 'Infinity'::numeric
                          OR m.tipo IS NULL OR m.tipo NOT IN ('ENTRADA', 'SALIDA', 'DEVOLUCION')) THEN NULL
             ELSE sum(CASE WHEN m.tipo = 'SALIDA' THEN -m.cantidad ELSE m.cantidad END) END AS cantidad
    FROM movimientos_inventario m
    WHERE (p_articulo IS NULL OR m.articulo_id = p_articulo) AND (p_almacen IS NULL OR m.almacen_id = p_almacen)
      AND (p_lote IS NULL OR (m.articulo_id, m.almacen_id) IN (SELECT c.articulo_id, c.almacen_id FROM claves c))
    GROUP BY m.articulo_id, m.almacen_id, m.lote_id
), activas AS (
    SELECT r.* FROM reservas_materiales r
    WHERE r.id IS DISTINCT FROM p_excluir_reserva
      AND upper(btrim(coalesce(r.estado, ''))) NOT IN ('LIBERADA', 'CANCELADA', 'CONSUMIDA')
      AND (p_articulo IS NULL OR r.articulo_id = p_articulo) AND (p_almacen IS NULL OR r.almacen_id = p_almacen)
      AND (p_lote IS NULL OR (r.articulo_id, r.almacen_id) IN (SELECT c.articulo_id, c.almacen_id FROM claves c))
), reservas AS (
    SELECT r.articulo_id, r.almacen_id, r.lote_id,
           CASE WHEN bool_or(r.cantidad IS NULL OR r.cantidad < 0 OR r.cantidad >= 'Infinity'::numeric) THEN NULL
                ELSE sum(r.cantidad) END AS cantidad
    FROM activas r
    GROUP BY r.articulo_id, r.almacen_id, r.lote_id
), restricciones AS (
    SELECT b.*, cantidad_restringida_calidad(b.usos, p_uso, b.vigente, b.cantidad_asignada) AS cantidad
    FROM saldos_bloqueo_lote b
    WHERE (p_articulo IS NULL OR b.articulo_id = p_articulo)
      AND (p_almacen IS NULL OR b.almacen_id IS NULL OR b.almacen_id = p_almacen)
      AND (p_lote IS NULL OR EXISTS (SELECT 1 FROM claves c WHERE c.articulo_id = b.articulo_id
                                   AND (b.almacen_id IS NULL OR c.almacen_id = b.almacen_id)))
), restricciones_netas AS (
    SELECT b.articulo_id, b.almacen_id, b.lote_id, b.reserva_id,
           CASE WHEN b.cantidad IS NULL THEN NULL
                WHEN b.id = p_bloqueo_exento THEN greatest(b.cantidad - p_cantidad_exenta, 0)
                ELSE b.cantidad END AS cantidad
    FROM restricciones b
), bloqueos AS (
    SELECT b.articulo_id, b.almacen_id, b.lote_id,
           CASE WHEN count(b.cantidad) = count(*) THEN sum(b.cantidad) END AS cantidad,
           sum(CASE WHEN r.id IS NOT NULL THEN b.cantidad ELSE 0 END) AS cruce
    FROM restricciones_netas b
    LEFT JOIN activas r ON r.id = b.reserva_id AND r.articulo_id = b.articulo_id
        AND r.almacen_id = b.almacen_id AND r.lote_id = b.lote_id AND r.cantidad > 0
    GROUP BY b.articulo_id, b.almacen_id, b.lote_id
), saldos AS (
    SELECT m.articulo_id, m.almacen_id, m.lote_id FROM movimientos m
    UNION SELECT r.articulo_id, r.almacen_id, r.lote_id FROM reservas r
    UNION SELECT b.articulo_id, b.almacen_id, b.lote_id FROM bloqueos b WHERE b.almacen_id IS NOT NULL
), cantidades AS (
    SELECT s.*,
           CASE WHEN m.articulo_id IS NULL THEN 0 ELSE m.cantidad END AS existentes,
           CASE WHEN r.articulo_id IS NULL THEN 0 ELSE r.cantidad END AS reservadas,
           CASE WHEN b.lote_id IS NULL THEN 0 ELSE b.cantidad END AS bloqueadas,
           CASE WHEN g.lote_id IS NULL THEN 0 ELSE g.cantidad END AS bloqueo_global,
           coalesce(b.cruce, 0) AS cruce
    FROM saldos s
    LEFT JOIN movimientos m ON m.articulo_id = s.articulo_id AND m.almacen_id = s.almacen_id
        AND m.lote_id IS NOT DISTINCT FROM s.lote_id
    LEFT JOIN reservas r ON r.articulo_id = s.articulo_id AND r.almacen_id = s.almacen_id
        AND r.lote_id IS NOT DISTINCT FROM s.lote_id
    LEFT JOIN bloqueos b ON b.articulo_id = s.articulo_id AND b.almacen_id = s.almacen_id AND b.lote_id = s.lote_id
    LEFT JOIN bloqueos g ON g.articulo_id = s.articulo_id AND g.almacen_id IS NULL AND g.lote_id = s.lote_id
        AND m.cantidad > 0
), totales AS (
    SELECT c.articulo_id, c.almacen_id,
           CASE WHEN count(c.existentes) = count(*) THEN sum(c.existentes) END AS existentes_global,
           CASE WHEN count(c.reservadas) = count(*) THEN sum(c.reservadas) END AS reservadas_global,
           CASE WHEN count(c.bloqueadas + c.bloqueo_global) = count(*) THEN sum(c.bloqueadas + c.bloqueo_global) END
               AS bloqueadas_global,
           sum(c.cruce) AS cruce_global,
           bool_or(c.lote_id IS NULL AND c.reservadas > 0) AS reserva_sin_lote
    FROM cantidades c GROUP BY c.articulo_id, c.almacen_id
)
SELECT c.*, t.existentes_global, t.reservadas_global, t.bloqueadas_global, t.cruce_global, t.reserva_sin_lote
FROM cantidades c JOIN totales t USING (articulo_id, almacen_id);
$$;
