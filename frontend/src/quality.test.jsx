import assert from 'node:assert/strict';
import test from 'node:test';
import { renderToStaticMarkup as render } from 'react-dom/server';
import { Quality, qualityTabs } from './quality.jsx';
import { Controls, Inspections, limits } from './quality-inspections.jsx';
import { allowedActions, BlockDialog, Blocks, blockBody, decisionBody, Decisions, quantity, reprocessBody } from './quality-lots.jsx';
import { readExact } from './order-corrections.jsx';
import { decimal, parseQuality, saveQuality } from './quality-decimal.js';
import { stringify } from 'lossless-json';
import { pendingReconciliation, reconciliationActions, reconciliationKey } from './quality-reconciliation.jsx';

const quality = { roles: ['CALIDAD'] };
const inventory = { roles: ['INVENTARIO'] };
const block = { id: 'bloqueo', loteId: 'lote', almacenId: 'a', unidad: 'kg', pendienteDecision: 0, pendienteEjecucion: 7 };
const pending = { id: 'd', bloqueoId: block.id, cantidad: 7, decision: 'DESCARTE', estado: 'PENDIENTE_EJECUCION' };
const data = { lotes: [], almacenes: [], articulos: [], 'bloqueos-lote': [block], 'disposiciones-lote': [pending] };

test('conciliación separa permisos y conserva el reintento después del ajuste', t => {
  const row = { id: 'historica', bloqueoId: block.id, estado: 'PENDIENTE_CONCILIACION', cantidad: '1' };
  assert.deepEqual(reconciliationActions(['CALIDAD'], row, null), { without: true, with: false });
  assert.deepEqual(reconciliationActions(['INVENTARIO'], row, null), { without: false, with: true });
  assert.deepEqual(reconciliationActions(['OPERACION'], row, null), { without: false, with: false });
  assert.deepEqual(reconciliationActions(['CALIDAD'], { ...row, estado: 'NO_VERIFICADA' }, null), { without: false, with: false });
  const account = { usuarioId: 'u', roles: ['INVENTARIO'] };
  const storage = new Map([[reconciliationKey(account, row), JSON.stringify({ signature: JSON.stringify({ justificacion: 'Evidencia', movimientoId: 'm' }), key: 'k' })]]);
  const original = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: { getItem: key => storage.get(key) ?? null } });
  t.after(() => original ? Object.defineProperty(globalThis, 'sessionStorage', original) : delete globalThis.sessionStorage);
  const previous = pendingReconciliation(account, row);
  assert.equal(previous.movimientoId, 'm');
  assert.deepEqual(reconciliationActions(account.roles, { ...row, estado: 'CONCILIADA_CON_SALIDA' }, previous), { without: false, with: true });
  const view = render(<Decisions session={account} data={{ ...data, 'disposiciones-lote': [{ ...row, estado: 'CONCILIADA_CON_SALIDA' }] }} target={block.id} />);
  assert.match(view, /Reintentar conciliación/);
});

test('Calidad accede a cinco vistas, Inventario a dos y Operación a ninguna', () => {
  assert.equal(qualityTabs(quality).length, 5);
  assert.deepEqual(qualityTabs(inventory).map(t => t.key), ['bloqueos', 'disposiciones']);
  assert.equal(qualityTabs({ roles: ['OPERACION'] }).length, 0);
  assert.match(render(<Quality id="resultados" session={inventory} />), /no tiene acceso/);
});

test('los criterios incluyen cero y rechazan intervalos invertidos o vacíos', () => {
  assert.equal(stringify(limits(new URLSearchParams('minimo=0&maximo=1.5'))), '{"minimo":0,"maximo":1.5}');
  assert.equal(stringify(limits(new URLSearchParams('maximo=0'))), '{"maximo":0}');
  assert.throws(() => limits(new URLSearchParams('minimo=4&maximo=2')));
  assert.throws(() => limits(new URLSearchParams()));
});

test('compara los límites sin redondear y admite coma decimal', () => {
  assert.throws(() => limits(new URLSearchParams('minimo=1.0000000000000001&maximo=1')), /supera/);
  assert.throws(() => limits(new URLSearchParams('minimo=-1&maximo=-1.0000000000000001')), /supera/);
  assert.throws(() => decimal('1,2.3'));
  assert.equal(String(decimal('1,0000000000000001')), '1.0000000000000001');
});

test('lee, edita y envía límites y mediciones como números JSON exactos', async t => {
  const text = '{"criterio":{"maximo":1.0000000000000001},"valor":1.0000000000000002,"numero":1}';
  const detail = parseQuality(text);
  assert.equal(detail.numero, 1);
  assert.equal(String(detail.valor), '1.0000000000000002');
  const sent = [];
  t.mock.method(globalThis, 'fetch', async (url, opts) => {
    if (opts.body) sent.push(opts.body);
    return Response.json({ headerName: 'X-CSRF', token: 'test' });
  });
  await saveQuality('controles-calidad', 'id', { criterio: detail.criterio });
  await saveQuality('resultados-inspeccion', null, { valor: decimal(String(detail.valor)) });
  assert.deepEqual(sent, ['{"criterio":{"maximo":1.0000000000000001}}', '{"valor":1.0000000000000002}']);
});

test('una cuenta de Calidad puede vincular por ID aun sin acceso al listado de reservas', t => {
  const storage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: { getItem: () => null } });
  t.after(() => {
    if (storage) Object.defineProperty(globalThis, 'sessionStorage', storage);
    else delete globalThis.sessionStorage;
  });
  const html = render(<BlockDialog session={quality} data={{ ...data, 'reservas-materiales': null }} />);
  assert.match(html, /name="reservaId"/);
  const form = new URLSearchParams('loteId=l&almacenId=a&cantidad=1&motivo=Prueba&usos=RESERVA');
  assert.equal(blockBody(form).reservaId, null);
  form.set('reservaId', ' 10000000-0000-0000-0000-000000000001 ');
  assert.equal(blockBody(form).reservaId, form.get('reservaId').trim());
});

test('indica criterios históricos no evaluables y conserva el enlace a la inspección', () => {
  const catalog = { productos: [], 'versiones-producto': [], 'operaciones-producto': [],
    'controles-calidad': [{ id: 'c', nombre: 'Peso', criterio: { max: 2 } }] };
  assert.match(render(<Controls data={catalog} />), /No evaluable/);
  const html = render(<Inspections data={{ lotes: [], inspecciones: [{ id: 'i', loteId: 'l', estado: 'PENDIENTE' }] }} />);
  assert.match(html, /#calidad\/resultados:i/);
});

test('exige usos y conserva la cantidad decimal y la reserva afectada', () => {
  const form = new URLSearchParams('loteId=l&almacenId=a&cantidad=0.000001&reservaId=r&motivo=Revisión');
  assert.throws(() => blockBody(form), /uso/);
  form.append('usos', 'RESERVA');
  form.append('usos', 'SALIDA_GENERAL');
  assert.deepEqual(blockBody(form), { loteId: 'l', almacenId: 'a', cantidad: '0.000001', reservaId: 'r',
    motivo: 'Revisión', usosRestringidos: ['RESERVA', 'SALIDA_GENERAL'] });
});

test('no confunde el saldo cero con una cantidad desconocida', () => {
  assert.equal(quantity(0, 'kg'), '0 kg');
  assert.equal(quantity(null, 'kg'), 'Sin verificar');
  assert.doesNotMatch(render(<Blocks session={inventory} data={data} />), /Nuevo bloqueo/);
  assert.match(render(<Blocks session={quality} data={data} />), /Nuevo bloqueo/);
});

test('solo Inventario confirma y solo Calidad anula una salida pendiente', () => {
  const page = session => render(<Decisions session={session} data={data} target={block.id} />);
  assert.match(page(inventory), /Confirmar salida/);
  assert.doesNotMatch(page(inventory), /Anular salida/);
  assert.match(page(quality), /Anular salida/);
  assert.doesNotMatch(page(quality), /Confirmar salida|Nueva disposición/);
  assert.deepEqual(allowedActions(['CALIDAD', 'INVENTARIO'], { estado: 'EJECUTADA' }),
    { confirm: false, cancel: false, remaining: false });
});

test('un remanente conserva el reproceso original y un reproceso nuevo exige destino', () => {
  const form = new URLSearchParams('decision=REPROCESO&cantidad=3&justificacion=Revisado');
  assert.throws(() => decisionBody(form, block));
  form.set('operacionOrdenId', 'op');
  assert.equal(decisionBody(form, block).operacionOrdenId, 'op');
  form.set('decision', 'LIBERACION');
  assert.deepEqual(decisionBody(form, block, { id: 'origen' }), { bloqueoId: block.id, cantidad: '3',
    decision: 'LIBERACION', reprocesoOrigenId: 'origen', operacionOrdenId: null, justificacion: 'Revisado' });
});

test('la salida de reproceso usa el contexto autorizado y compara decimales sin redondear', () => {
  const b = { articuloId: 'art', loteId: 'lot', almacenId: 'alm' };
  const r = readExact('{"id":"rep","operacionOrdenId":"op","disponibleReproceso":1.0000000000000001}');
  assert.deepEqual(reprocessBody(b, r, '1,0000000000000001'), { tipo: 'SALIDA', articuloId: 'art', loteId: 'lot',
    almacenId: 'alm', cantidad: '1.0000000000000001', operacionOrdenId: 'op', reprocesoId: 'rep' });
  assert.throws(() => reprocessBody(b, r, '1.0000000000000002'), /supera/);
  assert.throws(() => reprocessBody(b, r, '0'), /positiva/);
  assert.throws(() => reprocessBody({ ...b, almacenId: null }, r, '1'), /Faltan datos/);
  assert.throws(() => reprocessBody(b, { ...r, disponibleReproceso: null }, '1'), /Faltan datos/);
});

test('solo Inventario puede iniciar el consumo de una autorización vigente', () => {
  const b = { ...block, articuloId: 'art', almacenId: 'a' };
  const r = { id: 'reproceso', bloqueoId: b.id, decision: 'REPROCESO', estado: 'AUTORIZADA', disponibleReproceso: '0.0000001', operacionOrdenId: 'op' };
  const view = session => render(<Decisions session={session} data={{ ...data, 'bloqueos-lote': [b], 'disposiciones-lote': [r] }} target={b.id} />);
  assert.match(view(inventory), /Consumir reproceso/);
  assert.doesNotMatch(view(quality), /Consumir reproceso/);
});
