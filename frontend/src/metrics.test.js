import assert from 'node:assert/strict';
import test from 'node:test';
import { datosDe } from '../../optifacotry-api/src/main/resources/static/ordenes-produccion/comun.js';
import { completedOrder, formatPlannedQuantity, normalize, orderMetrics, totalsByUnit } from './metrics.js';

test('conserva las metas fraccionarias pequeñas y sus totales visibles', () => {
  assert.equal(formatPlannedQuantity(0.00012345), '0,00012345');
  assert.equal(formatPlannedQuantity(0.000000000000000000001), '0,000000000000000000001');
  const [total] = totalsByUnit([{ cantidadObjetivo: 0.1 }, { cantidadObjetivo: 0.2 }]);
  assert.equal(formatPlannedQuantity(total.target), '0,3');
  assert.equal(formatPlannedQuantity(0), '0');
  assert.equal(formatPlannedQuantity(null), '—');
});

test('el listado y la ficha muestran la misma meta exacta', () => {
  const order = {
    cantidadObjetivo: 1234567890123456,
    cantidadObjetivoExacta: '1234567890123456.000000000000000000001',
  };
  const expected = '1.234.567.890.123.456,000000000000000000001';
  assert.equal(formatPlannedQuantity(order.cantidadObjetivo), '1.234.567.890.123.456');
  assert.equal(formatPlannedQuantity(order.cantidadObjetivoExacta), expected);
  assert.equal(new Map(datosDe(order)).get('Cantidad objetivo'), expected);
  const [total] = totalsByUnit([order, { cantidadObjetivoExacta: '0.1' }]);
  assert.equal(total.target, '1234567890123456.100000000000000000001');
  assert.equal(formatPlannedQuantity('9007199254740993123456789'), '9.007.199.254.740.993.123.456.789');
});

test('does not substitute operation records for an unavailable consolidated report', () => {
  const data = {
    'ordenes-produccion': [{ id: 'order', versionId: 'v', cantidadObjetivo: 40 }],
    'versiones-producto': [{ id: 'v', productoId: 'p' }],
    productos: [{ id: 'p', unidad: 'unidades' }],
    'operaciones-orden': [
      { id: 'last', ordenId: 'order', secuencia: 2 },
      { id: 'first', ordenId: 'order', secuencia: 1 },
    ],
    'registros-produccion': [
      { id: 'a', operacionOrdenId: 'first', aceptadas: 50 },
      { id: 'b', operacionOrdenId: 'last', aceptadas: 31 },
    ],
    'correcciones-produccion': [
      { registroId: 'b', corregidoEn: '2026-01-01', valoresNuevos: { aceptadas: 22 } },
      { registroId: 'b', corregidoEn: '2026-01-02', valoresNuevos: { aceptadas: 24 } },
    ],
  };
  const [order] = orderMetrics(data);
  assert.equal(order.accepted, null);
  assert.equal(order.progress, null);
  for (const estado of ['SIN_OPERACION', 'SIN_REPORTES']) {
    const [unreported] = orderMetrics({ ...data, orderProgress: new Map([['order', { estado, aceptadas: 0 }]]) });
    assert.equal(unreported.accepted, null);
  }
});

test('keeps missing readings distinct from zero and aggregates compatible units only', () => {
  const [kilograms, units] = totalsByUnit([
    { product: { unidad: 'unidades' }, cantidadObjetivo: 100, accepted: 0, progress: 0 },
    { product: { unidad: 'unidades' }, cantidadObjetivo: 50, accepted: null, progress: null },
    { product: { unidad: 'kg' }, cantidadObjetivo: 5, accepted: 2, progress: 40 },
  ]);
  assert.deepEqual(kilograms, { unit: 'kg', target: '5', accepted: 2, complete: true, progress: 40 });
  assert.deepEqual(units, { unit: 'unidades', target: '150', accepted: 0, complete: false, progress: 0 });
  assert.equal(orderMetrics({ 'ordenes-produccion': [{ id: 'old', estado: 'COMPLETADA', cantidadObjetivo: 10 }] })[0].progress, null);
});

test('search matches case and accents consistently', () => {
  assert.equal(normalize('  ETIQUETACIÓN '), 'etiquetacion');
});

test('prefers consolidated production totals over legacy records', () => {
  const order = { id: 'order', cantidadObjetivo: 100 };
  const [summary] = orderMetrics({
    'ordenes-produccion': [order],
    orderProgress: new Map([[order.id, { estado: 'PARCIAL', aceptadas: 30 }]]),
  });
  assert.equal(summary.progress, 30);
});

test('counts finalized and closed orders as completed and keeps cancelled orders distinct', () => {
  assert.deepEqual(['PROGRAMADA', 'FINALIZADA', 'CANCELADA', 'CERRADA'].filter(state => completedOrder.has(state)),
    ['FINALIZADA', 'CERRADA']);
});
