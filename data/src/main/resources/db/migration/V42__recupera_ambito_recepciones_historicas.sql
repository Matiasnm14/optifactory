-- NFKC equipara variantes de ancho. Se eliminan caracteres invisibles de formato
-- y se unifican los separadores sin cambiar mayúsculas ni los identificadores históricos.
CREATE FUNCTION clave_referencia_recepcion(referencia text)
RETURNS text LANGUAGE sql IMMUTABLE STRICT AS $$
    SELECT nullif(btrim(regexp_replace(
        regexp_replace(regexp_replace(normalize(referencia, NFKC), '[[:space:]]+', ' ', 'g'),
            U&'[\0001-\001F\007F-\009F\00AD\034F\061C\115F-\1160\17B4-\17B5\180B-\180F\200B-\200F\202A-\202E\2060-\206F\2800\3164\FE00-\FE0F\FEFF\FFA0\FFF0-\FFF8\+01BCA0-\+01BCA3\+01D173-\+01D17A\+0E0000-\+0E0FFF]',
            '', 'g'),
        '[[:space:]]+', ' ', 'g')), '');
$$;


-- Comparte el criterio de compra entre la recuperación por migración y la asignación manual.
-- La API aporta los detalles cuya justificación pasó la validación de texto visible.
-- Durante la migración las sobreentregas se reservan para revisión manual.
CREATE FUNCTION recepcion_historica_compra_coherente(
    p_recepcion uuid, p_area uuid, p_justificadas uuid[] DEFAULT ARRAY[]::uuid[]
)
RETURNS boolean LANGUAGE sql STABLE AS $$
WITH cabecera AS (
    SELECT r.proveedor_id, r.referencia_compra, clave_referencia_recepcion(r.referencia_compra) AS compra
    FROM recepciones r WHERE r.id = p_recepcion
), entrantes AS (
    SELECT d.articulo_id, d.cantidad_esperada, d.cantidad, d.referencia_linea_compra,
           clave_referencia_recepcion(d.referencia_linea_compra) AS linea,
           d.id = ANY(p_justificadas) AS justificada
    FROM detalles_recepcion d WHERE d.recepcion_id = p_recepcion
), lineas_afectadas AS (
    SELECT DISTINCT linea FROM entrantes WHERE linea IS NOT NULL
), previas AS (
    SELECT d.articulo_id, d.cantidad_esperada, d.cantidad, l.linea
    FROM cabecera c
    JOIN recepciones r ON r.area_id = p_area AND r.proveedor_id = c.proveedor_id
        AND r.id <> p_recepcion AND clave_referencia_recepcion(r.referencia_compra) = c.compra
    JOIN detalles_recepcion d ON d.recepcion_id = r.id
    JOIN lineas_afectadas l ON l.linea = clave_referencia_recepcion(d.referencia_linea_compra)
), cantidades AS (
    SELECT articulo_id, cantidad_esperada, cantidad, linea, true AS entrante, justificada FROM entrantes
    UNION ALL
    SELECT articulo_id, cantidad_esperada, cantidad, linea, false, false FROM previas
)
SELECT CASE
    WHEN c.referencia_compra IS NULL THEN NOT EXISTS (
        SELECT 1 FROM entrantes WHERE referencia_linea_compra IS NOT NULL OR cantidad_esperada IS NOT NULL)
    WHEN c.compra IS NULL OR c.proveedor_id IS NULL THEN false
    ELSE NOT EXISTS (
        SELECT 1 FROM cantidades GROUP BY linea
        HAVING linea IS NULL
            OR count(DISTINCT articulo_id) <> 1 OR count(DISTINCT cantidad_esperada) <> 1
            OR bool_or(articulo_id IS NULL OR cantidad_esperada IS NULL OR cantidad_esperada <= 0
                        OR cantidad_esperada >= 'Infinity'::numeric OR cantidad IS NULL
                        OR cantidad <= 0 OR cantidad >= 'Infinity'::numeric)
            OR (bool_or(entrante AND NOT justificada)
                AND sum(cantidad) FILTER (WHERE NOT entrante OR NOT justificada) > min(cantidad_esperada))
    )
END FROM cabecera c;
$$;

-- Solo se recupera el ámbito si todos los detalles tienen evidencia de la misma área.
-- Se incorporan los candidatos uno por uno para validar también los recuperados antes.
DO $$
DECLARE
    recuperable record;
BEGIN
    FOR recuperable IN
        WITH areas_detalles AS (
            SELECT d.recepcion_id,
                   CASE WHEN l.articulo_id = d.articulo_id
                         AND NOT EXISTS (
                             SELECT 1
                             FROM movimientos_inventario m
                             LEFT JOIN movimientos_inventario origen ON origen.id = m.movimiento_origen_id
                             LEFT JOIN lotes lote_origen ON lote_origen.id = origen.lote_id
                             LEFT JOIN operaciones_orden op_lote_origen ON op_lote_origen.id = lote_origen.operacion_origen_id
                             LEFT JOIN ordenes_produccion orden_lote_origen ON orden_lote_origen.id = op_lote_origen.orden_id
                             LEFT JOIN operaciones_orden op_origen ON op_origen.id = origen.operacion_orden_id
                             LEFT JOIN ordenes_produccion orden_origen ON orden_origen.id = op_origen.orden_id
                             WHERE m.detalle_recepcion_id = d.id
                               AND (m.lote_id IS DISTINCT FROM d.lote_id OR m.articulo_id IS DISTINCT FROM d.articulo_id
                                    OR m.operacion_orden_id IS NOT NULL OR m.intervencion_id IS NOT NULL
                                    OR origen.intervencion_id IS NOT NULL
                                    OR coalesce(orden_lote_origen.area_id, lote_origen.area_id) <> coalesce(o.area_id, l.area_id)
                                    OR orden_origen.area_id <> coalesce(o.area_id, l.area_id))
                         )
                        THEN coalesce(o.area_id, l.area_id) END AS area_id
            FROM detalles_recepcion d
            LEFT JOIN lotes l ON l.id = d.lote_id
            LEFT JOIN operaciones_orden op ON op.id = l.operacion_origen_id
            LEFT JOIN ordenes_produccion o ON o.id = op.orden_id
            JOIN recepciones r ON r.id = d.recepcion_id AND r.area_id IS NULL
        )
        SELECT r.id, min(a.area_id::text)::uuid AS area_id
        FROM areas_detalles a JOIN recepciones r ON r.id = a.recepcion_id
        GROUP BY r.id, r.recibida_en
        HAVING count(a.area_id) = count(*) AND count(DISTINCT a.area_id) = 1
        ORDER BY r.recibida_en NULLS LAST, r.id
    LOOP
        IF recepcion_historica_compra_coherente(recuperable.id, recuperable.area_id) THEN
            UPDATE recepciones SET area_id = recuperable.area_id WHERE id = recuperable.id;
        END IF;
    END LOOP;
END;
$$;
