ALTER TABLE lotes ADD CONSTRAINT uq_lote_origen UNIQUE (id, operacion_origen_id);

CREATE TABLE porciones_lote (
    id uuid PRIMARY KEY,
    lote_id uuid NOT NULL,
    origen_id uuid NOT NULL,
    orden_id uuid NOT NULL,
    padre_id uuid,
    cantidad numeric NOT NULL CHECK (cantidad > 0),
    unidad text NOT NULL CHECK (btrim(unidad) <> ''),
    estado text NOT NULL CHECK (estado IN ('ACTIVA', 'DIVIDIDA', 'ACEPTADA', 'DESCARTADA')),
    UNIQUE (id, lote_id),
    UNIQUE (id, orden_id),
    FOREIGN KEY (lote_id, origen_id) REFERENCES lotes (id, operacion_origen_id),
    FOREIGN KEY (origen_id, orden_id) REFERENCES operaciones_orden (id, orden_id),
    FOREIGN KEY (padre_id, lote_id) REFERENCES porciones_lote (id, lote_id)
);

CREATE UNIQUE INDEX uq_porcion_raiz ON porciones_lote (lote_id) WHERE padre_id IS NULL;
CREATE INDEX idx_porciones_padre ON porciones_lote (padre_id);

CREATE TABLE pasos_porcion_lote (
    id uuid PRIMARY KEY,
    porcion_id uuid NOT NULL,
    orden_id uuid NOT NULL,
    operacion_id uuid NOT NULL,
    tipo text NOT NULL CHECK (tipo IN ('PROCESO', 'REPROCESO', 'ACEPTACION', 'DESCARTE')),
    responsable_id uuid NOT NULL REFERENCES usuarios (id),
    registrado_en timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (porcion_id, orden_id) REFERENCES porciones_lote (id, orden_id),
    FOREIGN KEY (operacion_id, orden_id) REFERENCES operaciones_orden (id, orden_id)
);

CREATE INDEX idx_pasos_porcion ON pasos_porcion_lote (porcion_id, registrado_en, id);
