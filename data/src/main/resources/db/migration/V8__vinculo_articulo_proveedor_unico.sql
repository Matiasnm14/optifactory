CREATE UNIQUE INDEX uq_articulo_proveedores_articulo_proveedor_referencia
    ON articulo_proveedores (articulo_id, proveedor_id, referencia) NULLS NOT DISTINCT
    WHERE articulo_id IS NOT NULL AND proveedor_id IS NOT NULL;
