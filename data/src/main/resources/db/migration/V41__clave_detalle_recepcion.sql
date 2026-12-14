ALTER TABLE detalles_recepcion ADD COLUMN clave_operacion uuid;
CREATE UNIQUE INDEX uq_detalles_recepcion_clave_operacion
    ON detalles_recepcion (recepcion_id, clave_operacion)
    WHERE clave_operacion IS NOT NULL;
