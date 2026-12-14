CREATE INDEX idx_traza_salida_operacion ON movimientos_inventario (operacion_orden_id)
    WHERE tipo = 'SALIDA' AND operacion_orden_id IS NOT NULL;
CREATE INDEX idx_traza_devolucion_origen ON movimientos_inventario (movimiento_origen_id)
    WHERE tipo = 'DEVOLUCION';
CREATE INDEX idx_traza_paso_operacion ON pasos_porcion_lote (operacion_id, porcion_id);
