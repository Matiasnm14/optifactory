import test from 'node:test';
import assert from 'node:assert/strict';
import { correctionBody, readExact, sources } from './order-corrections.jsx';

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
