ALTER TABLE operaciones_orden
    ADD CONSTRAINT uq_operaciones_orden_id_orden UNIQUE (id, orden_id);

ALTER TABLE ordenes_produccion
    ADD COLUMN operacion_consolidacion_id uuid,
    ADD CONSTRAINT fk_ordenes_operacion_consolidacion
        FOREIGN KEY (operacion_consolidacion_id, id) REFERENCES operaciones_orden (id, orden_id);

CREATE INDEX idx_registros_produccion_operacion ON registros_produccion (operacion_orden_id);

CREATE TABLE reportes_avance_orden (
    id uuid PRIMARY KEY,
    orden_id uuid NOT NULL REFERENCES ordenes_produccion (id),
    operacion_orden_id uuid NOT NULL,
    linea_id uuid NOT NULL REFERENCES lineas (id),
    turno_id uuid NOT NULL REFERENCES turnos (id),
    revision bigint NOT NULL CHECK (revision > 0),
    clave_operacion uuid NOT NULL,
    procesadas numeric NOT NULL CHECK (procesadas >= 0),
    aceptadas numeric NOT NULL CHECK (aceptadas >= 0),
    rechazadas numeric NOT NULL CHECK (rechazadas >= 0),
    pendientes numeric NOT NULL CHECK (pendientes >= 0),
    resultado_final boolean NOT NULL,
    descripcion varchar(2000) NOT NULL CHECK (length(trim(descripcion)) > 0),
    responsable_id uuid NOT NULL REFERENCES usuarios (id),
    registrado_en timestamptz NOT NULL,
    CONSTRAINT ck_reporte_avance_desglose CHECK (procesadas = aceptadas + rechazadas + pendientes),
    CONSTRAINT ck_reporte_avance_final_sin_pendientes CHECK (NOT resultado_final OR pendientes = 0),
    CONSTRAINT uq_reporte_avance_revision UNIQUE (orden_id, revision),
    CONSTRAINT uq_reporte_avance_clave UNIQUE (orden_id, clave_operacion),
    CONSTRAINT fk_reporte_avance_operacion FOREIGN KEY (operacion_orden_id, orden_id)
        REFERENCES operaciones_orden (id, orden_id)
);

CREATE UNIQUE INDEX uq_reporte_avance_final ON reportes_avance_orden (orden_id) WHERE resultado_final;
