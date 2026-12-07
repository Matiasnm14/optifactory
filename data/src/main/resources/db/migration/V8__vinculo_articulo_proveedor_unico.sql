ALTER TABLE articulo_proveedores
    ADD CONSTRAINT uq_articulo_proveedores_articulo_proveedor
        UNIQUE (articulo_id, proveedor_id);
