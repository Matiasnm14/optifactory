CREATE TABLE habilitaciones_correccion_cerrada (
    id uuid PRIMARY KEY,
    usuario_id uuid NOT NULL REFERENCES usuarios(id),
    area_id uuid NOT NULL REFERENCES areas(id),
    otorgada_por uuid NOT NULL REFERENCES usuarios(id),
    otorgada_en timestamptz NOT NULL,
    retirada_por uuid REFERENCES usuarios(id),
    retirada_en timestamptz,
    CONSTRAINT chk_habilitacion_retiro_completo CHECK ((retirada_por IS NULL) = (retirada_en IS NULL))
);

CREATE UNIQUE INDEX ux_habilitacion_correccion_cerrada_vigente
    ON habilitaciones_correccion_cerrada (usuario_id, area_id)
    WHERE retirada_en IS NULL;

ALTER TABLE correcciones_produccion
    ADD COLUMN reporte_id uuid REFERENCES reportes_avance_orden(id),
    ADD COLUMN habilitacion_id uuid REFERENCES habilitaciones_correccion_cerrada(id),
    ADD COLUMN correccion_anterior_id uuid REFERENCES correcciones_produccion(id),
    ADD COLUMN revision bigint,
    ADD COLUMN clave_operacion uuid,
    ADD CONSTRAINT uq_correcciones_produccion_clave_operacion UNIQUE (clave_operacion),
    ADD CONSTRAINT chk_correccion_produccion_nueva CHECK (
        num_nonnulls(registro_id, reporte_id) = 1
        AND revision IS NOT NULL
        AND revision > 0
        AND (revision = 1) = (correccion_anterior_id IS NULL)
        AND clave_operacion IS NOT NULL
        AND valores_anteriores IS NOT NULL
        AND valores_nuevos IS NOT NULL
        AND motivo IS NOT NULL
        AND responsable_id IS NOT NULL
        AND corregido_en IS NOT NULL
    ) NOT VALID;

CREATE UNIQUE INDEX ux_correccion_produccion_revision_registro
    ON correcciones_produccion (registro_id, revision)
    WHERE registro_id IS NOT NULL AND revision IS NOT NULL;

CREATE UNIQUE INDEX ux_correccion_produccion_revision_reporte
    ON correcciones_produccion (reporte_id, revision)
    WHERE reporte_id IS NOT NULL AND revision IS NOT NULL;
