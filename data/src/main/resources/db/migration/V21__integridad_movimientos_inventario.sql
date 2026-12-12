-- Restringe registros nuevos sin reinterpretar los movimientos históricos.
ALTER TABLE movimientos_inventario
    ADD CONSTRAINT ck_movimiento_tipo_valido
        CHECK (tipo IS NOT NULL AND tipo IN ('ENTRADA', 'SALIDA', 'DEVOLUCION')) NOT VALID,
    ADD CONSTRAINT ck_movimiento_cantidad_positiva
        CHECK (cantidad IS NOT NULL AND cantidad > 0 AND cantidad <> 'NaN'::numeric
               AND cantidad < 'Infinity'::numeric) NOT VALID;
