import assert from 'node:assert/strict';
import { test } from 'node:test';
import { formatOrderQuantity, loadOrderDetail } from './order-detail.js';

const id = '00000000-0000-0000-0000-000000000197';
const orderUrl = `/api/v1/ordenes-produccion/${id}`;

test('abre el detalle por UUID sin consultar el listado y conserva el desglose oficial', async t => {
  const order = { id, versionId: 'v1', areaId: 'a1', turnoId: 't1', inicioProgramado: '2026-12-14T15:00:00Z' };
  const progress = { estado: 'CONFIRMADO', cantidadObjetivo: 100, procesadas: 100, aceptadas: 95,
    rechazadas: 5, pendientes: 0, aceptadasFaltantes: 5 };
  const routes = new Map([
    [orderUrl, order], [`${orderUrl}/avance`, progress],
    ['/api/v1/versiones-producto/v1', { productoId: 'p1', version: 2 }],
    ['/api/v1/productos/p1', { nombre: 'Producto de prueba', unidad: 'kg' }],
    ['/api/v1/areas/a1', { nombre: 'Área de prueba' }],
    ['/api/v1/turnos/t1', { nombre: 'Turno de prueba' }],
    ['/api/v1/ordenes-produccion/programacion/zona-horaria', { zonaHoraria: 'America/La_Paz' }],
  ]);
  const signal = new AbortController().signal;
  const fetch = t.mock.method(globalThis, 'fetch', async (path, options) => {
    assert.ok(routes.has(path), `Solicitud inesperada: ${path}`);
    assert.equal(options.signal, signal);
    return Response.json(routes.get(path));
  });

  const detail = await loadOrderDetail(id, signal);
  assert.equal(fetch.mock.callCount(), routes.size);
  assert.equal(detail.shift.nombre, 'Turno de prueba');
  assert.equal(detail.product.unidad, 'kg');
  assert.equal(detail.timeZone, 'America/La_Paz');
  assert.deepEqual(detail.progress, progress);
});

test('una orden fuera de alcance no consulta avances ni catálogos', async t => {
  const fetch = t.mock.method(globalThis, 'fetch', async path => {
    assert.equal(path, orderUrl);
    return Response.json({}, { status: 404 });
  });
  await assert.rejects(loadOrderDetail(id), { status: 404 });
  assert.equal(fetch.mock.callCount(), 1);
  await assert.rejects(loadOrderDetail('uuid-invalido'), { status: 404 });
  assert.equal(fetch.mock.callCount(), 1);
});

test('un catálogo no visible conserva el detalle y los datos ausentes se distinguen del cero', async t => {
  t.mock.method(globalThis, 'fetch', async path => {
    if (path === orderUrl) return Response.json({ id, areaId: 'a1' });
    if (path === `${orderUrl}/avance`) return Response.json({ estado: 'SIN_REPORTES', aceptadas: null });
    assert.equal(path, '/api/v1/areas/a1');
    return Response.json({}, { status: 403 });
  });

  const detail = await loadOrderDetail(id);
  assert.equal(detail.area, null);
  assert.equal(detail.progress.estado, 'SIN_REPORTES');
  assert.equal(formatOrderQuantity(detail.progress.aceptadas, 'kg'), 'Sin datos');
  assert.equal(formatOrderQuantity(0, 'kg'), '0 kg');
});
