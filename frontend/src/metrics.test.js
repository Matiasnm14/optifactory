import assert from 'node:assert/strict';
import test from 'node:test';
import { normalize, orderMetrics, totalsByUnit } from './metrics.js';

test('counts accepted output from the final operation and its latest correction only', () => {
  const [order] = orderMetrics({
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
  });
  assert.equal(order.accepted, 24);
  assert.equal(order.progress, 60);
});

test('keeps missing readings distinct from zero and aggregates compatible units only', () => {
  const [kilograms, units] = totalsByUnit([
    { product: { unidad: 'unidades' }, cantidadObjetivo: 100, accepted: 0, progress: 0 },
    { product: { unidad: 'unidades' }, cantidadObjetivo: 50, accepted: null, progress: null },
    { product: { unidad: 'kg' }, cantidadObjetivo: 5, accepted: 2, progress: 40 },
  ]);
  assert.deepEqual(kilograms, { unit: 'kg', target: 5, accepted: 2, complete: true, progress: 40 });
  assert.deepEqual(units, { unit: 'unidades', target: 150, accepted: 0, complete: false, progress: 0 });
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
