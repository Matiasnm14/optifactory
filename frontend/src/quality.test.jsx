import assert from 'node:assert/strict';
import test from 'node:test';
import { renderToStaticMarkup as render } from 'react-dom/server';
import { Quality, qualityTabs } from './quality.jsx';
import { Controls, Inspections, limits } from './quality-inspections.jsx';
import { allowedActions, Blocks, blockBody, decisionBody, Decisions, quantity } from './quality-lots.jsx';

const quality = { roles: ['CALIDAD'] };
const inventory = { roles: ['INVENTARIO'] };
const block = { id: 'bloqueo', loteId: 'lote', almacenId: 'a', unidad: 'kg', pendienteDecision: 0, pendienteEjecucion: 7 };
const pending = { id: 'd', bloqueoId: block.id, cantidad: 7, decision: 'DESCARTE', estado: 'PENDIENTE_EJECUCION' };
const data = { lotes: [], almacenes: [], articulos: [], 'bloqueos-lote': [block], 'disposiciones-lote': [pending] };

test('Calidad accede a cinco vistas, Inventario a dos y Operación a ninguna', () => {
  assert.equal(qualityTabs(quality).length, 5);
  assert.deepEqual(qualityTabs(inventory).map(t => t.key), ['bloqueos', 'disposiciones']);
  assert.equal(qualityTabs({ roles: ['OPERACION'] }).length, 0);
  assert.match(render(<Quality id="resultados" session={inventory} />), /no tiene acceso/);
});

test('los criterios incluyen cero y rechazan intervalos invertidos o vacíos', () => {
  assert.deepEqual(limits(new URLSearchParams('minimo=0&maximo=1.5')), { minimo: 0, maximo: 1.5 });
  assert.deepEqual(limits(new URLSearchParams('maximo=0')), { maximo: 0 });
  assert.throws(() => limits(new URLSearchParams('minimo=4&maximo=2')));
  assert.throws(() => limits(new URLSearchParams()));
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
