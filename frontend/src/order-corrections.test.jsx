import test from 'node:test';
import assert from 'node:assert/strict';
import { correctionBody, readExact, sendCorrection, sources } from './order-corrections.jsx';

const context = { origenId: 'a', tipoOrigen: 'AVANCE_OPERACION' };
const form = changes => new URLSearchParams({ procesadas: '1.0000000000000001', aceptadas: '1',
  rechazadas: '0,0000000000000001', pendientes: '0', motivo: ' Recuento ', ...changes });

test('conserva decimales y envía la revisión nula explícita', () => {
  const result = correctionBody(context, form());
  assert.equal(result.ultimaCorreccionIdEsperada, null);
  assert.equal(result.motivo, 'Recuento');
  assert.equal(result.cantidades.procesadas, readExact('{"total":1.0000000000000001}').total);
  assert.equal(result.cantidades.rechazadas, '0.0000000000000001');
  assert.equal(readExact('1E-16'), result.cantidades.rechazadas);
  assert.throws(() => correctionBody(context, form({ procesadas: '1' })), /sumar/);
});

test('exige motivo y cantidades completas no negativas', () => {
  for (const changes of [{ motivo: ' ' }, { aceptadas: '' }, { pendientes: '-1' }, { procesadas: 'NaN' }]) {
    assert.throws(() => correctionBody(context, form(changes)));
  }
});

test('protege el resultado final y conserva la referencia de la revisión', () => {
  const report = { ...context, tipoOrigen: 'REPORTE_GLOBAL', ultimaCorreccionId: 'r' };
  assert.throws(() => correctionBody(report, form({ aceptadas: '0', pendientes: '1' }), true), /cero pendientes/);
  assert.equal(correctionBody(report, form(), true).ultimaCorreccionIdEsperada, 'r');
});

test('separa órdenes y deja los reportes globales anteriores en modo consulta', () => {
  const records = sources('a', [{ ordenId: 'a', id: 1 }, { ordenId: 'b', id: 2 }],
    [{ operacionOrdenId: 1 }, { operacionOrdenId: 2 }], [{ revision: 3 }, { revision: 2 }]);
  assert.equal(records.length, 3);
  assert.equal(records[0].obsolete, false);
  assert.equal(records[1].obsolete, true);
  assert.equal(records[2].operacionOrdenId, 1);
});

test('conserva la corrección y su clave ante una respuesta perdida y rechaza datos distintos', async () => {
  const values = new Map();
  const storage = { getItem: key => values.get(key) || null, setItem: (key, value) => values.set(key, value), removeItem: key => values.delete(key) };
  const body = correctionBody(context, form()), sent = [];
  const send = async (_, payload) => { sent.push(payload); if (sent.length === 1) throw new Error('sin conexión'); };
  await assert.rejects(sendCorrection('k', body, false, storage, send, () => 'clave-1'));
  await assert.rejects(sendCorrection('k', { ...body, motivo: 'Otro' }, false, storage, send, () => 'clave-2'), /pendiente/);
  assert.equal(JSON.parse(storage.getItem('k')).claveOperacion, 'clave-1');
  await sendCorrection('k', body, false, storage, send, () => 'clave-2');
  assert.deepEqual(sent.map(x => x.claveOperacion), ['clave-1', 'clave-1']);
  assert.equal(storage.getItem('k'), null);
});

test('un rechazo definitivo inicial libera el intento, pero un reintento rechazado conserva la clave', async () => {
  const values = new Map();
  const storage = { getItem: key => values.get(key) || null, setItem: (key, value) => values.set(key, value), removeItem: key => values.delete(key) };
  const body = correctionBody(context, form());
  const denied = async () => { throw Object.assign(new Error('prohibido'), { status: 403 }); };
  await assert.rejects(sendCorrection('k', body, false, storage, denied, () => 'clave'));
  assert.equal(storage.getItem('k'), null);
  await assert.rejects(sendCorrection('k', body, false, storage, async () => { throw new Error('conexión'); }, () => 'clave'));
  await assert.rejects(sendCorrection('k', body, false, storage, denied, () => 'nueva'));
  assert.equal(JSON.parse(storage.getItem('k')).claveOperacion, 'clave');
});
