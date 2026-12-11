-- Planes preventivos (#45)
ALTER TABLE planes_preventivos ADD CONSTRAINT chk_planes_preventivos_datos CHECK (
    (tipo_vencimiento = 'FECHA'
        AND fecha_base IS NOT NULL
        AND frecuencia_tiempo IS NOT NULL
        AND frecuencia_tiempo > interval '0'
        AND contador IS NULL
        AND frecuencia_uso IS NULL
        AND lectura_base IS NULL)
    OR
    (tipo_vencimiento = 'CONTADOR'
        AND contador IS NOT NULL
        AND btrim(contador) <> ''
        AND frecuencia_uso IS NOT NULL
        AND frecuencia_uso > 0
        AND lectura_base IS NOT NULL
        AND lectura_base >= 0
        AND fecha_base IS NULL
        AND frecuencia_tiempo IS NULL)
) NOT VALID;

CREATE INDEX idx_planes_preventivos_maquina_activo ON planes_preventivos (maquina_id, activo);

-- Revisiones preventivas (#46, #47, #48)
ALTER TABLE revisiones_preventivas
    ADD COLUMN vencimiento_en timestamptz,
    ADD COLUMN lectura_objetivo numeric,
    ADD COLUMN resultado text,
    ADD COLUMN completada_en timestamptz,
    ADD COLUMN responsable_id uuid;

ALTER TABLE revisiones_preventivas ADD CONSTRAINT fk_revisiones_preventivas_responsable_id
    FOREIGN KEY (responsable_id) REFERENCES usuarios (id);

ALTER TABLE revisiones_preventivas ADD CONSTRAINT chk_revisiones_preventivas_estado CHECK (
    estado IS NULL OR estado IN ('PENDIENTE', 'PROGRAMADA', 'COMPLETADA')
) NOT VALID;

ALTER TABLE revisiones_preventivas ADD CONSTRAINT chk_revisiones_preventivas_ventana CHECK (
    inicio_indisponibilidad IS NULL
    OR fin_indisponibilidad IS NULL
    OR fin_indisponibilidad > inicio_indisponibilidad
) NOT VALID;

ALTER TABLE revisiones_preventivas ADD CONSTRAINT chk_revisiones_preventivas_resultado CHECK (
    estado <> 'COMPLETADA'
    OR (resultado IS NOT NULL AND btrim(resultado) <> '' AND completada_en IS NOT NULL)
) NOT VALID;

CREATE UNIQUE INDEX ux_revisiones_preventivas_plan_clave
    ON revisiones_preventivas (plan_id, clave_vencimiento)
    WHERE clave_vencimiento IS NOT NULL;

CREATE INDEX idx_revisiones_preventivas_plan_estado
    ON revisiones_preventivas (plan_id, estado);

CREATE INDEX idx_revisiones_preventivas_ventana
    ON revisiones_preventivas (inicio_indisponibilidad, fin_indisponibilidad)
    WHERE ventana_confirmada = true;
