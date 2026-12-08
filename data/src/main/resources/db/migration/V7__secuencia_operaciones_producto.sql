ALTER TABLE operaciones_producto
    ADD CONSTRAINT uq_operaciones_producto_version_secuencia
        UNIQUE (version_id, secuencia);
