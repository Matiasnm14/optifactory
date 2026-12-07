ALTER TABLE ordenes_produccion
    ADD COLUMN area_id uuid NOT NULL,
    ADD CONSTRAINT fk_ordenes_produccion_area_id FOREIGN KEY (area_id) REFERENCES areas (id);

CREATE INDEX idx_ordenes_produccion_area_id ON ordenes_produccion (area_id);

CREATE SEQUENCE ordenes_produccion_codigo_seq
    AS bigint
    START WITH 1
    NO CYCLE
    OWNED BY ordenes_produccion.codigo;
