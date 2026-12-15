import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  formatOrderDate, formatOrderQuantity, loadOrder, loadOrderCatalogs, loadOrderProgress, loadOrderResourcePage,
  loadOrderShift, loadOrderTimeZone,
} from './order-detail.js';

const id = '00000000-0000-0000-0000-000000000197';
const orderUrl = `/api/v1/ordenes-produccion/${id}`;

test('abre el detalle por UUID sin consultar el listado y conserva el desglose oficial', async t => {
  const order = { id, codigo: 'OP-000197', versionId: 'v1', areaId: 'a1', turnoId: 't1', inicioProgramado: '2026-12-14T15:00:00Z' };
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

  const base = await loadOrder(id, signal);
  assert.deepEqual(base, order);
  assert.equal(fetch.mock.callCount(), 1);
  const [catalogs, officialProgress, shift, zone] = await Promise.all([
    loadOrderCatalogs(base.versionId, base.areaId, signal),
    loadOrderProgress(id, signal),
    loadOrderShift(base.turnoId, signal),
    loadOrderTimeZone(signal),
  ]);
  assert.equal(fetch.mock.callCount(), routes.size);
  assert.equal(shift.nombre, 'Turno de prueba');
  assert.equal(catalogs.product.unidad, 'kg');
  assert.equal(zone.zonaHoraria, 'America/La_Paz');
  assert.deepEqual(officialProgress, progress);
});

test('una orden fuera de alcance no consulta avances ni catálogos', async t => {
  const fetch = t.mock.method(globalThis, 'fetch', async path => {
    assert.equal(path, orderUrl);
    return Response.json({}, { status: 404 });
  });
  await assert.rejects(loadOrder(id), { status: 404 });
  assert.equal(fetch.mock.callCount(), 1);
  await assert.rejects(loadOrder('uuid-invalido'), { status: 404 });
  assert.equal(fetch.mock.callCount(), 1);
});

test('los datos faltantes no se convierten en cero', () => {
  for (const value of [null, undefined, '', ' ', NaN, false]) {
    assert.equal(formatOrderQuantity(value, 'kg'), 'Sin datos');
  }
  assert.equal(formatOrderQuantity(0, 'kg'), '0 kg');
  assert.equal(formatOrderQuantity('0', 'kg'), '0 kg');
  assert.equal(formatOrderQuantity(0), '0');
  const formatter = new Intl.DateTimeFormat('es-BO', { timeZone: 'UTC' });
  assert.equal(formatOrderDate(null, formatter), 'Sin fecha');
  assert.equal(formatOrderDate('fecha inválida', formatter), 'Sin fecha');
});

test('el detalle usa la precisión del listado para metas y avances pequeños', () => {
  assert.equal(formatOrderQuantity(0.000123, 'kg'), '0,000123 kg');
  assert.equal(formatOrderQuantity('1234567890123456.000000000000000000001', 'kg'),
    '1.234.567.890.123.456,000000000000000000001 kg');
});

test('un catálogo no visible conserva el detalle y el estado del avance', async t => {
  t.mock.method(globalThis, 'fetch', async path => {
    if (path === orderUrl) return Response.json({ id, areaId: 'a1' });
    if (path === `${orderUrl}/avance`) return Response.json({ estado: 'SIN_REPORTES', aceptadas: null });
    assert.equal(path, '/api/v1/areas/a1');
    return Response.json({}, { status: 403 });
  });

  const order = await loadOrder(id);
  const catalogs = await loadOrderCatalogs(order.versionId, order.areaId);
  assert.equal(catalogs.area, null);
  const progress = await loadOrderProgress(order.id);
  assert.equal(progress.estado, 'SIN_REPORTES');
  assert.equal(formatOrderQuantity(progress.aceptadas, 'kg'), 'Sin datos');
});

test('un error de avance puede reintentarse sin consultar de nuevo la orden', async t => {
  let attempt = 0;
  const fetch = t.mock.method(globalThis, 'fetch', async path => {
    if (path === orderUrl) return Response.json({ id, cantidadObjetivo: 100 });
    assert.equal(path, `${orderUrl}/avance`);
    if (++attempt === 1) return Response.json({}, { status: 503 });
    return Response.json({ estado: 'PARCIAL', rechazadas: 0 });
  });
  const order = await loadOrder(id);
  await assert.rejects(loadOrderProgress(order.id), { status: 503 });
  assert.equal(order.cantidadObjetivo, 100);
  assert.equal((await loadOrderProgress(order.id)).rechazadas, 0);
  assert.equal(fetch.mock.callCount(), 3);
});

test('los recursos restringidos no se resuelven como una página vacía', async t => {
  t.mock.method(globalThis, 'fetch', async path => {
    if (path.includes('/reservas?')) return Response.json({}, { status: 403 });
    assert.equal(path, `${orderUrl}/paradas?page=0&size=20`);
    return Response.json({ content: [], page: { totalElements: 0 } });
  });
  await assert.rejects(loadOrderResourcePage(id, 'reservas', 0), { status: 403 });
  assert.deepEqual((await loadOrderResourcePage(id, 'paradas', 0)).content, []);
});

test('carga una sola página de recursos acotada a la orden', async t => {
  const page = { content: [{ id: 'reserva-2' }], page: { number: 1, size: 20, totalElements: 21, totalPages: 2 } };
  const signal = new AbortController().signal;
  const fetch = t.mock.method(globalThis, 'fetch', async (path, options) => {
    assert.equal(path, `${orderUrl}/reservas?page=1&size=20`);
    assert.equal(options.signal, signal);
    return Response.json(page);
  });
  assert.deepEqual(await loadOrderResourcePage(id, 'reservas', 1, signal), page);
  assert.equal(fetch.mock.callCount(), 1);
});
