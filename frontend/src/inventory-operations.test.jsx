import assert from 'node:assert/strict';
import test from 'node:test';
import { inventoryQuantity, postInventoryOnce } from './inventory-operations.jsx';

test('distingue el saldo cero de un saldo sin verificar y conserva fracciones', () => {
  assert.equal(inventoryQuantity(null), 'Sin verificar');
  assert.equal(inventoryQuantity(undefined), 'Sin verificar');
  assert.equal(inventoryQuantity(0), '0');
  assert.equal(inventoryQuantity('0.000123'), '0,000123');
});

test('un rechazo de permisos en un reintento conserva la clave del envío incierto', async t => {
  const items = new Map();
  globalThis.sessionStorage = {
    getItem: key => items.get(key) ?? null,
    setItem: (key, value) => items.set(key, value),
    removeItem: key => items.delete(key),
  };
  t.after(() => { delete globalThis.sessionStorage; });
  let calls = 0;
  const sent = [];
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url === '/api/v1/csrf') return Response.json({ headerName: 'X-CSRF', token: 'token' });
    sent.push(JSON.parse(options.body));
    calls++;
    if (calls === 1) throw new Error('respuesta perdida');
    if (calls === 2) return Response.json({}, { status: 403 });
    return Response.json({ id: 'original' });
  });
  const payload = { tipo: 'SALIDA', cantidad: '0.0000000000000001', reprocesoId: 'reproceso', operacionOrdenId: 'operacion' };
  await assert.rejects(postInventoryOnce('movimientos-inventario', 'test', payload));
  await assert.rejects(postInventoryOnce('movimientos-inventario', 'test', payload), { status: 403 });
  assert.ok(items.has('test'));
  assert.deepEqual(await postInventoryOnce('movimientos-inventario', 'test', payload), { id: 'original' });
  assert.equal(sent[0].claveOperacion, sent[1].claveOperacion);
  assert.equal(sent[1].claveOperacion, sent[2].claveOperacion);
  assert.equal(sent[2].reprocesoId, 'reproceso');
  assert.equal(sent[2].operacionOrdenId, 'operacion');
  assert.equal(sent[2].cantidad, '0.0000000000000001');
  assert.equal(items.has('test'), false);
});
