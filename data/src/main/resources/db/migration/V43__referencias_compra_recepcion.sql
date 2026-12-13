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

CREATE INDEX idx_recepciones_referencia_compra
    ON recepciones (area_id, proveedor_id, clave_referencia_recepcion(referencia_compra));
CREATE INDEX idx_detalles_recepcion_referencia_linea
    ON detalles_recepcion (recepcion_id, clave_referencia_recepcion(referencia_linea_compra));
