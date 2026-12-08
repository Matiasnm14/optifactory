UPDATE proveedores SET activo = true WHERE activo IS NULL;
UPDATE articulos SET activo = true WHERE activo IS NULL;
UPDATE articulos SET requiere_lote = false WHERE requiere_lote IS NULL;
