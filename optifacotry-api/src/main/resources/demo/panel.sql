-- Registros de ejemplo para el perfil demo, vinculados con los de monitoreo.sql.
INSERT INTO usuario_roles (id, usuario_id, rol_id, asignado_en)
SELECT CASE codigo
           WHEN 'INVENTARIO' THEN '21000000-0000-0000-0000-000000000003'::uuid
           WHEN 'CALIDAD' THEN '21000000-0000-0000-0000-000000000004'::uuid
       END,
       '20000000-0000-0000-0000-000000000001', id, current_timestamp - interval '1 day'
FROM roles WHERE codigo IN ('INVENTARIO', 'CALIDAD') ON CONFLICT DO NOTHING;

INSERT INTO articulos (id, codigo, nombre, categoria, unidad, requiere_lote, activo) VALUES
('91000000-0000-0000-0000-000000000001', 'MAT-001', 'Botellas de 500 ml', 'PRODUCTO', 'unidades', true, true),
('91000000-0000-0000-0000-000000000002', 'MAT-002', 'Tapas de 28 mm', 'INSUMO', 'unidades', false, true),
('91000000-0000-0000-0000-000000000003', 'MAT-003', 'Etiquetas autoadhesivas', 'INSUMO', 'unidades', false, true)
ON CONFLICT DO NOTHING;
INSERT INTO productos (id, codigo, nombre, unidad, articulo_id, activo) VALUES
('92000000-0000-0000-0000-000000000001', 'PRD-001', 'Botellas de 500 ml', 'unidades', '91000000-0000-0000-0000-000000000001', true)
ON CONFLICT DO NOTHING;
INSERT INTO versiones_producto (id, producto_id, version, creado_por, creado_en) VALUES
('93000000-0000-0000-0000-000000000001', '92000000-0000-0000-0000-000000000001', 1, '20000000-0000-0000-0000-000000000001', current_timestamp)
ON CONFLICT DO NOTHING;
INSERT INTO operaciones_producto (id, version_id, nombre, secuencia) VALUES
('94000000-0000-0000-0000-000000000001', '93000000-0000-0000-0000-000000000001', 'Envasado final', 1)
ON CONFLICT DO NOTHING;

UPDATE ordenes_produccion AS orden
SET version_id = COALESCE(orden.version_id, '93000000-0000-0000-0000-000000000001'::uuid),
    cantidad_objetivo = COALESCE(orden.cantidad_objetivo, ejemplo.meta)
FROM (VALUES
    ('80000000-0000-0000-0000-000000000001'::uuid, 5000),
    ('80000000-0000-0000-0000-000000000002'::uuid, 4000),
    ('80000000-0000-0000-0000-000000000004'::uuid, 3000)) AS ejemplo(id, meta)
WHERE orden.id = ejemplo.id AND (orden.version_id IS NULL OR orden.cantidad_objetivo IS NULL);
INSERT INTO operaciones_orden (id, orden_id, operacion_producto_id, secuencia, estado) VALUES
('95000000-0000-0000-0000-000000000001', '80000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000001', 1, 'EN_PRODUCCION'),
('95000000-0000-0000-0000-000000000002', '80000000-0000-0000-0000-000000000002', '94000000-0000-0000-0000-000000000001', 1, 'EN_PRODUCCION'),
('95000000-0000-0000-0000-000000000004', '80000000-0000-0000-0000-000000000004', '94000000-0000-0000-0000-000000000001', 1, 'PAUSADA')
ON CONFLICT DO NOTHING;
INSERT INTO registros_produccion (id, operacion_orden_id, linea_id, total, aceptadas, rechazadas, pendientes, responsable_id, registrado_en) VALUES
('96000000-0000-0000-0000-000000000001', '95000000-0000-0000-0000-000000000001', '30000000-0000-0000-0000-000000000001', 3800, 3750, 50, 0, '20000000-0000-0000-0000-000000000001', current_timestamp),
('96000000-0000-0000-0000-000000000002', '95000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000002', 1850, 1800, 50, 0, '20000000-0000-0000-0000-000000000001', current_timestamp),
('96000000-0000-0000-0000-000000000004', '95000000-0000-0000-0000-000000000004', '30000000-0000-0000-0000-000000000004', 1050, 1000, 50, 0, '20000000-0000-0000-0000-000000000001', current_timestamp)
ON CONFLICT DO NOTHING;

UPDATE maquinas SET codigo = 'EQ-01' WHERE id = '50000000-0000-0000-0000-000000000001' AND codigo IS NULL;
INSERT INTO maquinas (id, codigo, linea_id, nombre, ubicacion, activo) VALUES
('50000000-0000-0000-0000-000000000002', 'EQ-02', '30000000-0000-0000-0000-000000000004', 'Etiquetadora rotativa', 'Nave A', true),
('50000000-0000-0000-0000-000000000003', 'EQ-03', '30000000-0000-0000-0000-000000000007', 'Dosificadora', 'Nave B', true)
ON CONFLICT DO NOTHING;
INSERT INTO causas_parada (id, codigo, nombre, categoria, activo) VALUES
('97000000-0000-0000-0000-000000000001', 'AV-MEC', 'Falla mecánica', 'EQUIPO', true)
ON CONFLICT DO NOTHING;
INSERT INTO paradas (id, maquina_id, linea_id, orden_id, causa_id, inicio, descripcion, creado_por) VALUES
('97000000-0000-0000-0000-000000000002', '50000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000004', '80000000-0000-0000-0000-000000000004', '97000000-0000-0000-0000-000000000001', current_timestamp - interval '30 minutes', 'Etiquetadora detenida por falla mecánica', '20000000-0000-0000-0000-000000000001')
ON CONFLICT DO NOTHING;
INSERT INTO planes_preventivos (id, maquina_id, tipo_vencimiento, frecuencia_tiempo, fecha_base, actividades, activo) VALUES
('97000000-0000-0000-0000-000000000003', '50000000-0000-0000-0000-000000000003', 'FECHA', interval '1 month', current_timestamp, 'Verificar dosificación', true),
('97000000-0000-0000-0000-000000000004', '50000000-0000-0000-0000-000000000001', 'FECHA', interval '1 month', current_timestamp, 'Revisar calibración y sensores', true)
ON CONFLICT DO NOTHING;
INSERT INTO revisiones_preventivas (id, plan_id, maquina_id, clave_vencimiento, estado, vencimiento_en, inicio_indisponibilidad, fin_indisponibilidad, ventana_confirmada) VALUES
('97000000-0000-0000-0000-000000000005', '97000000-0000-0000-0000-000000000003', '50000000-0000-0000-0000-000000000003', 'DEMO-EQ03', 'PROGRAMADA', current_timestamp + interval '2 days', current_timestamp + interval '2 days', current_timestamp + interval '2 days 1 hour', true),
('97000000-0000-0000-0000-000000000006', '97000000-0000-0000-0000-000000000004', '50000000-0000-0000-0000-000000000001', 'DEMO-EQ01', 'PROGRAMADA', current_timestamp + interval '5 days', current_timestamp + interval '5 days', current_timestamp + interval '5 days 2 hours', true)
ON CONFLICT DO NOTHING;
UPDATE revisiones_preventivas AS revision
SET maquina_id = plan.maquina_id,
    vencimiento_en = COALESCE(revision.vencimiento_en, revision.inicio_indisponibilidad)
FROM planes_preventivos AS plan
WHERE revision.plan_id = plan.id AND revision.maquina_id IS NULL
  AND revision.id IN ('97000000-0000-0000-0000-000000000005', '97000000-0000-0000-0000-000000000006');

INSERT INTO almacenes (id, nombre, activo) VALUES
('98000000-0000-0000-0000-000000000001', 'Almacén de planta', true) ON CONFLICT DO NOTHING;
INSERT INTO lotes (id, articulo_id, codigo, fecha, operacion_origen_id) VALUES
('98000000-0000-0000-0000-000000000002', '91000000-0000-0000-0000-000000000001', 'LOTE-DEMO-024', current_date, '95000000-0000-0000-0000-000000000001'),
('98000000-0000-0000-0000-000000000003', '91000000-0000-0000-0000-000000000001', 'LOTE-DEMO-023', current_date, '95000000-0000-0000-0000-000000000001')
ON CONFLICT DO NOTHING;
UPDATE lotes SET operacion_origen_id = '95000000-0000-0000-0000-000000000001'
WHERE id IN ('98000000-0000-0000-0000-000000000002', '98000000-0000-0000-0000-000000000003')
  AND operacion_origen_id IS NULL;
INSERT INTO movimientos_inventario (id, tipo, articulo_id, lote_id, almacen_id, cantidad, responsable_id, registrado_en) VALUES
('98000000-0000-0000-0000-000000000006', 'ENTRADA', '91000000-0000-0000-0000-000000000002', NULL, '98000000-0000-0000-0000-000000000001', 5000, '20000000-0000-0000-0000-000000000001', current_timestamp),
('98000000-0000-0000-0000-000000000007', 'ENTRADA', '91000000-0000-0000-0000-000000000003', NULL, '98000000-0000-0000-0000-000000000001', 3000, '20000000-0000-0000-0000-000000000001', current_timestamp)
ON CONFLICT DO NOTHING;
INSERT INTO reservas_materiales (id, orden_id, articulo_id, almacen_id, cantidad, estado) VALUES
('98000000-0000-0000-0000-000000000004', '80000000-0000-0000-0000-000000000001', '91000000-0000-0000-0000-000000000002', '98000000-0000-0000-0000-000000000001', 1200, 'ACTIVA'),
('98000000-0000-0000-0000-000000000005', '80000000-0000-0000-0000-000000000002', '91000000-0000-0000-0000-000000000003', '98000000-0000-0000-0000-000000000001', 700, 'ACTIVA')
ON CONFLICT DO NOTHING;

INSERT INTO personas (id, identificacion, nombre, activo, area_id) VALUES
('99000000-0000-0000-0000-000000000001', 'EMP-143', 'Mariana Torres', true, '10000000-0000-0000-0000-000000000001'),
('99000000-0000-0000-0000-000000000002', 'EMP-187', 'Javier Ruiz', true, '10000000-0000-0000-0000-000000000001')
ON CONFLICT DO NOTHING;
INSERT INTO turnos (id, nombre, inicio, fin) VALUES
('99000000-0000-0000-0000-000000000003', 'Turno mañana', '06:00', '14:00') ON CONFLICT DO NOTHING;
INSERT INTO asignaciones_personal (id, persona_id, linea_id, inicio, responsable_id) VALUES
('99000000-0000-0000-0000-000000000004', '99000000-0000-0000-0000-000000000001', '30000000-0000-0000-0000-000000000001', current_timestamp - interval '2 hours', '20000000-0000-0000-0000-000000000001'),
('99000000-0000-0000-0000-000000000005', '99000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000001', current_timestamp - interval '2 hours', '20000000-0000-0000-0000-000000000001')
ON CONFLICT DO NOTHING;
INSERT INTO periodos_personal (id, persona_id, tipo, turno_id, inicio, fin) VALUES
('99000000-0000-0000-0000-000000000006', '99000000-0000-0000-0000-000000000001', 'TURNO', '99000000-0000-0000-0000-000000000003', current_timestamp - interval '2 hours', current_timestamp + interval '6 hours'),
('99000000-0000-0000-0000-000000000007', '99000000-0000-0000-0000-000000000002', 'AUSENCIA', NULL, current_timestamp - interval '2 hours', current_timestamp + interval '6 hours')
ON CONFLICT DO NOTHING;
INSERT INTO controles_calidad (id, version_id, operacion_id, nombre, unidad, criterio, obligatorio) VALUES
('99000000-0000-0000-0000-000000000008', '93000000-0000-0000-0000-000000000001', '94000000-0000-0000-0000-000000000001', 'Defectos de etiquetado', '%', '{"max":1.5}', true)
ON CONFLICT DO NOTHING;
INSERT INTO inspecciones (id, orden_id, lote_id, inspector_id, realizada_en, cantidad_muestras, estado) VALUES
('99000000-0000-0000-0000-000000000009', '80000000-0000-0000-0000-000000000001', '98000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000001', current_timestamp - interval '25 minutes', 100, 'RETENIDA'),
('99000000-0000-0000-0000-000000000010', '80000000-0000-0000-0000-000000000001', '98000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000001', current_timestamp - interval '70 minutes', 100, 'ACEPTADA')
ON CONFLICT DO NOTHING;
INSERT INTO resultados_inspeccion (id, inspeccion_id, control_id, valor, criterio_aplicado, resultado) VALUES
('99000000-0000-0000-0000-000000000011', '99000000-0000-0000-0000-000000000009', '99000000-0000-0000-0000-000000000008', '2.8', '{"max":1.5}', 'NO_CONFORME'),
('99000000-0000-0000-0000-000000000012', '99000000-0000-0000-0000-000000000010', '99000000-0000-0000-0000-000000000008', '0.6', '{"max":1.5}', 'CONFORME')
ON CONFLICT DO NOTHING;

INSERT INTO evaluaciones_interrupcion (id, orden_id, parada_id, origen, cantidad_pendiente, evaluada_en, autor_id) VALUES
('a1000000-0000-0000-0000-000000000001', '80000000-0000-0000-0000-000000000004', '97000000-0000-0000-0000-000000000002', 'MANUAL', 2000, current_timestamp, '20000000-0000-0000-0000-000000000001')
ON CONFLICT DO NOTHING;
INSERT INTO alternativas (id, evaluacion_id, nombre, descripcion, finalizacion_estimada, retraso, recursos_requeridos, restricciones)
SELECT items.id, evaluacion.id, items.nombre, items.descripcion, evaluacion.evaluada_en + items.duracion, items.duracion, items.recursos, items.restricciones
FROM evaluaciones_interrupcion evaluacion
CROSS JOIN (VALUES
    ('a1000000-0000-0000-0000-000000000002'::uuid, 'Reparar EQ-02', 'Reanudar la orden en su línea actual', interval '8 hours',
        '{"equipo":"Etiquetadora rotativa","personal":"1 técnico","materiales":"Kit de rodamiento"}'::jsonb, '{"calidad":"Verificar alineación"}'::jsonb),
    ('a1000000-0000-0000-0000-000000000003'::uuid, 'Usar otra línea', 'Trasladar el lote pendiente a Etiquetado 01', interval '6 hours',
        '{"equipo":"Etiquetado 01","personal":"1 operario","materiales":"Sin insumos adicionales"}'::jsonb, '{"calidad":"Inspección de la primera muestra"}'::jsonb)
) AS items(id, nombre, descripcion, duracion, recursos, restricciones)
WHERE evaluacion.id = 'a1000000-0000-0000-0000-000000000001'
ON CONFLICT DO NOTHING;
