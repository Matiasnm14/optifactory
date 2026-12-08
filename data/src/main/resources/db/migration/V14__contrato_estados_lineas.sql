-- Conserva el histórico anterior. Toda escritura nueva debe usar el contrato de HU-01.
ALTER TABLE historial_estados_operativos ADD CONSTRAINT ck_estado_linea_codigo
    CHECK (linea_id IS NULL OR (estado IS NOT NULL AND estado IN ('OPERANDO', 'DISPONIBLE', 'DETENIDA')))
    NOT VALID;
ALTER TABLE historial_estados_operativos ADD CONSTRAINT ck_estado_linea_fuente
    CHECK (linea_id IS NULL OR (tipo_fuente IS NOT NULL AND tipo_fuente IN ('MANUAL', 'INTEGRADA')))
    NOT VALID;
