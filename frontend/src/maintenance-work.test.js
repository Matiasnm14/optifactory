import test from 'node:test';
import assert from 'node:assert/strict';
import { saveMaintenanceWork } from './maintenance-work.js';

const memory = () => {
  const values = new Map();
  return { getItem: key => values.get(key) ?? null, setItem: (key, value) => values.set(key, value),
    removeItem: key => values.delete(key) };
};

test('reintenta con la misma clave después de un resultado incierto', async () => {
  const storage = memory(), sent = [], body = { diagnostico: 'Falla', repuestos: [] };
  const input = { storage, storageKey: 'trabajo', body, newKey: () => 'clave-original', send: async payload => {
    sent.push(payload); if (sent.length === 1) throw new Error('sin conexión'); return payload;
  } };
  await assert.rejects(saveMaintenanceWork(input));
  await assert.rejects(saveMaintenanceWork({ ...input, body: { ...body, diagnostico: 'Otro' } }), /pendiente/);
  await saveMaintenanceWork({ ...input, newKey: () => 'clave-distinta' });
  assert.deepEqual(sent.map(item => item.claveOperacion), ['clave-original', 'clave-original']);
  assert.equal(storage.getItem('trabajo'), null);
});

test('conserva un envío incierto ante 403 y limpia un rechazo inicial definitivo', async () => {
  const storage = memory(), body = { diagnostico: 'Falla' };
  const base = { storage, storageKey: 'trabajo', body, newKey: () => 'clave' };
  await assert.rejects(saveMaintenanceWork({ ...base, send: async () => { throw new Error('conexión'); } }));
  await assert.rejects(saveMaintenanceWork({ ...base, send: async () => { throw Object.assign(new Error('prohibido'), { status: 403 }); } }));
  assert.ok(storage.getItem('trabajo'));
  storage.removeItem('trabajo');
  await assert.rejects(saveMaintenanceWork({ ...base, send: async () => { throw Object.assign(new Error('inválido'), { status: 400 }); } }));
  assert.equal(storage.getItem('trabajo'), null);
});
