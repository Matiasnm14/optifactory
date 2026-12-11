CREATE TABLE trabajos_intervencion (
    id uuid PRIMARY KEY,
    intervencion_id uuid NOT NULL REFERENCES intervenciones(id),
    clave_operacion uuid NOT NULL,
    diagnostico text NOT NULL,
    actividades text NOT NULL,
    responsable_id uuid NOT NULL REFERENCES usuarios(id),
    registrado_en timestamptz NOT NULL,
    CONSTRAINT uq_trabajo_intervencion_clave UNIQUE (intervencion_id, clave_operacion)
);

CREATE INDEX idx_trabajos_intervencion_fecha ON trabajos_intervencion (intervencion_id, registrado_en DESC, id);

CREATE TABLE repuestos_trabajo_intervencion (
    id uuid PRIMARY KEY,
    trabajo_id uuid NOT NULL REFERENCES trabajos_intervencion(id),
    articulo_id uuid NOT NULL REFERENCES articulos(id),
    cantidad numeric NOT NULL CHECK (cantidad > 0),
    unidad text NOT NULL CHECK (length(trim(unidad)) > 0),
    CONSTRAINT uq_repuesto_trabajo_articulo UNIQUE (trabajo_id, articulo_id)
);
