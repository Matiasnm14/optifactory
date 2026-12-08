ALTER TABLE ordenes_produccion
    ADD COLUMN area_id uuid;

ALTER TABLE lineas
    ADD CONSTRAINT uq_lineas_id_area_id UNIQUE (id, area_id);

-- Las órdenes existentes heredan el área que ya determinaba su visibilidad.
UPDATE ordenes_produccion AS orden
SET area_id = linea.area_id
FROM lineas AS linea
WHERE orden.linea_id = linea.id AND linea.area_id IS NOT NULL;

DO $$
DECLARE
    ordenes_sin_area bigint;
BEGIN
    SELECT count(*) INTO ordenes_sin_area
    FROM ordenes_produccion
    WHERE area_id IS NULL;

    IF ordenes_sin_area > 0 THEN
        RAISE EXCEPTION USING
            ERRCODE = '23502',
            MESSAGE = 'No se puede inferir el área de todas las órdenes de producción existentes.',
            DETAIL = format('%s órdenes no tienen una línea con área.', ordenes_sin_area),
            HINT = 'Asigne a esas órdenes una línea con área antes de volver a ejecutar V10.';
    END IF;
END;
$$;

ALTER TABLE ordenes_produccion
    ALTER COLUMN area_id SET NOT NULL,
    ADD CONSTRAINT fk_ordenes_produccion_area_id FOREIGN KEY (area_id) REFERENCES areas (id),
    ADD CONSTRAINT fk_ordenes_produccion_linea_area
        FOREIGN KEY (linea_id, area_id) REFERENCES lineas (id, area_id);

CREATE INDEX idx_ordenes_produccion_area_id ON ordenes_produccion (area_id);
CREATE INDEX idx_ordenes_produccion_linea_area ON ordenes_produccion (linea_id, area_id);

CREATE SEQUENCE ordenes_produccion_codigo_seq
    AS bigint
    START WITH 1
    NO CYCLE
    OWNED BY ordenes_produccion.codigo;

DO $$
DECLARE
    mayor_numero bigint;
BEGIN
    -- Acepta los folios generados con seis dígitos mínimos que caben en la secuencia.
    SELECT max(numero)::bigint INTO mayor_numero
    FROM (
        SELECT CASE WHEN codigo ~ '^OP-([0-9]{6}|[1-9][0-9]{6,18})$'
                    THEN substring(codigo FROM 4)::numeric END AS numero
        FROM ordenes_produccion
    ) AS folios
    WHERE numero BETWEEN 1 AND 9223372036854775807;

    IF mayor_numero = 9223372036854775807 THEN
        RAISE EXCEPTION USING
            ERRCODE = '22003',
            MESSAGE = 'La secuencia de folios de producción no tiene números disponibles.',
            HINT = 'Revise el folio OP-9223372036854775807 antes de volver a ejecutar V10.';
    ELSIF mayor_numero IS NOT NULL THEN
        PERFORM setval('ordenes_produccion_codigo_seq', mayor_numero, true);
    END IF;
END;
$$;
