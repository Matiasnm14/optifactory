-- Los movimientos previos conservan su vínculo y pueden representar varias entradas físicas.
ALTER TABLE movimientos_inventario
    ADD COLUMN contabilizacion_recepcion boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT ck_contabilizacion_recepcion
        CHECK (NOT contabilizacion_recepcion OR
               (detalle_recepcion_id IS NOT NULL AND tipo IS NOT NULL AND tipo = 'ENTRADA'));

CREATE UNIQUE INDEX uq_movimientos_detalle_recepcion
    ON movimientos_inventario (detalle_recepcion_id)
    WHERE contabilizacion_recepcion;

CREATE INDEX idx_movimientos_detalle_recepcion_historial
    ON movimientos_inventario (detalle_recepcion_id)
    WHERE detalle_recepcion_id IS NOT NULL;
