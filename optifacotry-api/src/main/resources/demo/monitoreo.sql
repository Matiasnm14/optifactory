-- Datos identificables y repetibles de una base exclusivamente local.
INSERT INTO areas (id, nombre, activo) VALUES
('10000000-0000-0000-0000-000000000001', 'Envasado', true),
('10000000-0000-0000-0000-000000000002', 'Preparación', true),
('10000000-0000-0000-0000-000000000003', 'Expansión', true),
('10000000-0000-0000-0000-000000000004', 'Etiquetado', true),
('10000000-0000-0000-0000-000000000005', 'Mezclado', true)
ON CONFLICT (id) DO UPDATE SET nombre=EXCLUDED.nombre, activo=EXCLUDED.activo;
INSERT INTO usuarios (id, nombre, referencia_autenticacion, areas_ids, activo)
VALUES ('20000000-0000-0000-0000-000000000001', 'Sebas · Demo local', 'sebas-sst',
 ARRAY['10000000-0000-0000-0000-000000000001'::uuid,'10000000-0000-0000-0000-000000000002'::uuid,'10000000-0000-0000-0000-000000000003'::uuid,'10000000-0000-0000-0000-000000000004'::uuid,'10000000-0000-0000-0000-000000000005'::uuid], true)
ON CONFLICT (id) DO UPDATE SET nombre=EXCLUDED.nombre, areas_ids=EXCLUDED.areas_ids, activo=EXCLUDED.activo;
INSERT INTO usuario_roles (id, usuario_id, rol_id, asignado_en)
SELECT '21000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001', id, current_timestamp - interval '1 day'
FROM roles WHERE codigo = 'SUPERVISION_PRODUCCION' ON CONFLICT DO NOTHING;
INSERT INTO usuario_roles (id, usuario_id, rol_id, asignado_en)
SELECT '21000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000001', id, current_timestamp - interval '1 day'
FROM roles WHERE codigo = 'MANTENIMIENTO' ON CONFLICT DO NOTHING;
INSERT INTO lineas (id, area_id, nombre, ubicacion, capacidad, unidad_capacidad, periodo_capacidad, dotacion_minima, activo) VALUES
('30000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','Envasado 01','Nave A · Línea 1',1200,'unidades','1 hour',3,true),
('30000000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001','Envasado 02','Nave A · Línea 2',1000,'unidades','1 hour',3,true),
('30000000-0000-0000-0000-000000000003','10000000-0000-0000-0000-000000000004','Etiquetado 01','Nave A · Línea 3',1800,'unidades','1 hour',2,true),
('30000000-0000-0000-0000-000000000004','10000000-0000-0000-0000-000000000004','Etiquetado 02','Nave A · Línea 4',1500,'unidades','1 hour',2,true),
('30000000-0000-0000-0000-000000000005','10000000-0000-0000-0000-000000000005','Mezclado 01','Nave B · Zona 1',800,'kg','1 hour',2,true),
('30000000-0000-0000-0000-000000000006','10000000-0000-0000-0000-000000000005','Mezclado 02','Nave B · Zona 2',600,'kg','1 hour',2,true),
('30000000-0000-0000-0000-000000000007','10000000-0000-0000-0000-000000000002','Preparación 01','Nave B · Zona 3',500,'kg','1 hour',2,true),
('30000000-0000-0000-0000-000000000008','10000000-0000-0000-0000-000000000002','Preparación 02','Nave B · Zona 4',450,'kg','1 hour',2,true),
('30000000-0000-0000-0000-000000000009','10000000-0000-0000-0000-000000000002','Reserva 01','Nave B · Reserva',NULL,NULL,NULL,NULL,false)
ON CONFLICT (id) DO UPDATE SET area_id=EXCLUDED.area_id, nombre=EXCLUDED.nombre,
    ubicacion=EXCLUDED.ubicacion, capacidad=EXCLUDED.capacidad,
    unidad_capacidad=EXCLUDED.unidad_capacidad, periodo_capacidad=EXCLUDED.periodo_capacidad,
    dotacion_minima=EXCLUDED.dotacion_minima, activo=EXCLUDED.activo;
INSERT INTO fuentes_integracion (id,nombre,tipo,tiempo_maximo_silencio,ultima_comunicacion_valida)
VALUES ('40000000-0000-0000-0000-000000000001','Fuente de ejemplo · Envasado','SIMULADA',interval '5 minutes',current_timestamp - interval '20 minutes') ON CONFLICT DO NOTHING;
INSERT INTO maquinas (id,linea_id,fuente_id,nombre,activo) VALUES
('50000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000002','40000000-0000-0000-0000-000000000001','Envasadora de ejemplo',true) ON CONFLICT DO NOTHING;
UPDATE maquinas SET identificador_externo = 'SIM-01'
WHERE id = '50000000-0000-0000-0000-000000000001';
INSERT INTO mensajes_recibidos (id,fuente_id,maquina_id,valido,origen_en,recibido_en) VALUES
('60000000-0000-0000-0000-000000000001','40000000-0000-0000-0000-000000000001','50000000-0000-0000-0000-000000000001',true,current_timestamp - interval '20 minutes',current_timestamp - interval '20 minutes') ON CONFLICT DO NOTHING;
INSERT INTO historial_estados_operativos (id,linea_id,estado,tipo_fuente,responsable_id,origen_en,recibido_en)
SELECT ('70000000-0000-0000-0000-' || lpad(n::text,12,'0'))::uuid,
       ('30000000-0000-0000-0000-' || lpad(n::text,12,'0'))::uuid,
       CASE WHEN n IN (1,5) THEN 'OPERANDO' WHEN n IN (3,6) THEN 'DISPONIBLE' ELSE 'DETENIDA' END,
       'MANUAL','20000000-0000-0000-0000-000000000001',current_timestamp,current_timestamp
FROM generate_series(1,7) n WHERE n <> 2 ON CONFLICT DO NOTHING;
INSERT INTO historial_estados_operativos (id,linea_id,estado,tipo_fuente,mensaje_id,origen_en,recibido_en) VALUES
('70000000-0000-0000-0000-000000000002','30000000-0000-0000-0000-000000000002','OPERANDO','INTEGRADA','60000000-0000-0000-0000-000000000001',current_timestamp - interval '20 minutes',current_timestamp - interval '20 minutes') ON CONFLICT DO NOTHING;
-- Órdenes de ejemplo para el esquema actual.
INSERT INTO ordenes_produccion (id,codigo,linea_id,area_id,estado) VALUES
('80000000-0000-0000-0000-000000000001','OP-DEMO-001','30000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','EN_PRODUCCION'),
('80000000-0000-0000-0000-000000000002','OP-DEMO-002','30000000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001','EN_PRODUCCION'),
('80000000-0000-0000-0000-000000000004','OP-DEMO-004','30000000-0000-0000-0000-000000000004','10000000-0000-0000-0000-000000000004','PAUSADA') ON CONFLICT DO NOTHING;

-- Orden para ensayar la transmisión a SIM-01.
INSERT INTO productos (id,codigo,nombre,unidad,activo) VALUES
('81000000-0000-0000-0000-000000000001','PROD-SIM-DEMO','Producto de prueba','unidades',true)
ON CONFLICT (id) DO NOTHING;
INSERT INTO versiones_producto (id,producto_id,version,creado_en) VALUES
('82000000-0000-0000-0000-000000000001','81000000-0000-0000-0000-000000000001',1,current_timestamp)
ON CONFLICT (id) DO NOTHING;
INSERT INTO ordenes_produccion (id,codigo,version_id,cantidad_objetivo,fecha_objetivo,area_id,estado,creado_por,creado_en)
VALUES ('83000000-0000-0000-0000-000000000001','OP-SIM-DEMO','82000000-0000-0000-0000-000000000001',
        25,current_date + 7,'10000000-0000-0000-0000-000000000001','BORRADOR',
        '20000000-0000-0000-0000-000000000001',current_timestamp)
ON CONFLICT (id) DO NOTHING;
