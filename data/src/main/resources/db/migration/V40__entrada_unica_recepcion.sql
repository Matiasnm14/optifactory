CREATE UNIQUE INDEX uq_movimientos_detalle_recepcion
    ON movimientos_inventario (detalle_recepcion_id)
    WHERE detalle_recepcion_id IS NOT NULL;
