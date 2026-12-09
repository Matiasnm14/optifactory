ALTER TABLE inspecciones ADD COLUMN registro_por_muestras boolean NOT NULL DEFAULT false;

CREATE TABLE muestras_inspeccion (
    id uuid PRIMARY KEY,
    inspeccion_id uuid NOT NULL REFERENCES inspecciones (id),
    numero integer NOT NULL CHECK (numero > 0),
    CONSTRAINT uq_muestras_inspeccion_numero UNIQUE (inspeccion_id, numero),
    CONSTRAINT uq_muestras_id_inspeccion UNIQUE (id, inspeccion_id)
);

CREATE TABLE controles_inspeccion (
    id uuid PRIMARY KEY,
    inspeccion_id uuid NOT NULL REFERENCES inspecciones (id) ON DELETE CASCADE,
    control_id uuid NOT NULL REFERENCES controles_calidad (id),
    nombre text,
    unidad text,
    criterio jsonb,
    obligatorio boolean NOT NULL,
    CONSTRAINT uq_controles_inspeccion_control UNIQUE (inspeccion_id, control_id)
);

ALTER TABLE resultados_inspeccion
    ADD COLUMN muestra_id uuid,
    ADD COLUMN unidad text,
    ADD CONSTRAINT uq_resultados_muestra_control UNIQUE (muestra_id, control_id),
    ADD CONSTRAINT ck_resultados_muestra_referencias CHECK (
        muestra_id IS NULL OR (inspeccion_id IS NOT NULL AND control_id IS NOT NULL)
    ),
    ADD CONSTRAINT fk_resultados_muestra_inspeccion FOREIGN KEY (muestra_id, inspeccion_id)
        REFERENCES muestras_inspeccion (id, inspeccion_id);

CREATE INDEX idx_resultados_inspeccion_inspeccion_id ON resultados_inspeccion (inspeccion_id);
