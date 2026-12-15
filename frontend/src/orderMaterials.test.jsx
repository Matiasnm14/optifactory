import assert from 'node:assert/strict';
import test from 'node:test';
import { renderToStaticMarkup as render } from 'react-dom/server';
import { EventList, NeedsTable, ReservationActions, needsReplacement } from './orderMaterials.jsx';

test('solo ofrece liberar una reserva vigente con cantidad verificable', () => {
  const actions = (estado, cantidad) => render(<ReservationActions reservation={{ estado, cantidad }} />);
  assert.match(actions('ACTIVA', 3), /Liberar/);
  assert.doesNotMatch(actions('ACTIVA', null), /Liberar/);
  for (const state of ['LIBERADA', 'CANCELADA', 'CONSUMIDA']) {
    assert.doesNotMatch(actions(state, 3), /Liberar/);
    assert.match(actions(state, 3), /Ver historial/);
  }
});

test('el historial identifica responsables y motivos sin inventar eventos anteriores', () => {
  assert.match(render(<EventList events={[]} />), /Sin eventos registrados/);
  const html = render(<EventList events={[
    { id: '2', accion: 'LIBERACION', responsableNombre: 'Ana', cantidad: 4, motivo: 'Orden pausada' },
    { id: '1', accion: 'RESERVA', responsableId: 'usr-1', cantidad: 4 },
  ]} />);
  assert.match(html, /Liberación · 4.*Ana.*Orden pausada.*Reserva · 4.*usr-1/);
});

test('separa lo pendiente de la falta de stock y solo permite reservar con saldo y demanda', () => {
  const material = { articuloId: '1', nombre: 'Resina', unidad: 'kg', requerida: 10, reservada: 4, coberturaUtilizable: 4,
    pendiente: 6, disponible: 2, faltante: 4 };
  const view = (changes, open = true) => render(<NeedsTable rows={[{ ...material, ...changes }]} open={open} />);
  assert.match(view({}), /Resina.*kg.*>10<.*>4<.*>6<.*>2<.*>4<.*Reservar/);
  assert.doesNotMatch(view({}, false), /Reservar/);
  assert.doesNotMatch(view({ disponible: 0 }), /Reservar/);
  assert.doesNotMatch(view({ pendiente: 0 }), /Reservar/);
  assert.match(view({ pendiente: null }), /Sin verificar/);
});

test('un saldo desconocido no confirma un faltante y permite elegir solo opciones verificadas', () => {
  const material = { articuloId: '1', nombre: 'Resina', unidad: 'kg', requerida: 100, reservada: 0, coberturaUtilizable: 0,
    pendiente: 100, disponible: null, faltante: null, opciones: [] };
  const view = () => render(<NeedsTable rows={[material]} open />);
  assert.match(view(), /<td>Sin verificar<\/td><td>Sin verificar<\/td>/);
  assert.doesNotMatch(view(), /Reservar/);
  material.opciones.push({ almacenId: '1', disponible: 3 });
  assert.match(view(), /Reservar/);
});

test('una reprogramación señala qué reserva liberar y permite reservar después de la liberación', () => {
  const material = { articuloId: '1', nombre: 'Resina', unidad: 'kg', requerida: 10, reservada: 10,
    coberturaUtilizable: 0, porLiberar: 10, pendiente: 10, disponible: 10, faltante: 0, vigenciaRequerida: '2027-03-03' };
  const reservation = { id: 'r1', articuloId: '1', estado: 'ACTIVA', loteVencimiento: '2027-03-02' };
  const view = changes => render(<NeedsTable rows={[{ ...material, ...changes }]} reservations={[reservation]} open />);
  assert.match(view({}), /Cobertura por fecha.*10 kg vencen antes del 2027-03-03.*Libera las reservas/);
  assert.match(view({}), /Ver reserva a liberar/);
  assert.doesNotMatch(view({}), />Reservar</);
  assert.equal(needsReplacement(reservation, material), true);
  assert.equal(needsReplacement({ ...reservation, loteVencimiento: '2027-03-03' }, material), false);
  assert.equal(needsReplacement({ ...reservation, estado: 'LIBERADA' }, material), false);
  assert.equal(needsReplacement({ estado: 'ACTIVA' }, material), false);
  assert.match(view({ reservada: 0, porLiberar: 0 }), />Reservar</);
  assert.match(view({ reservada: 7, porLiberar: 7 }), />Reservar</);
});
