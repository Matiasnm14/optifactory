-- Consultas de HU-01: último estado por línea y órdenes activas de la página.
CREATE INDEX idx_estado_linea_actualizacion ON historial_estados_operativos
    (linea_id, (coalesce(origen_en, recibido_en)) DESC, recibido_en DESC, id DESC);

CREATE INDEX idx_orden_activa_linea ON ordenes_produccion (linea_id)
    WHERE estado IN ('EN_PRODUCCION', 'PAUSADA');
