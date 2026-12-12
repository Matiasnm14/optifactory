ALTER TABLE repuestos_trabajo_intervencion
    DROP CONSTRAINT uq_repuesto_trabajo_articulo,
    ADD COLUMN movimiento_id uuid UNIQUE REFERENCES movimientos_inventario (id);
