import test from 'node:test';
import assert from 'node:assert/strict';
import { changedEstimate, pageForResource, updateSparePart } from './maintenance-state.js';

test('cambiar artículo elimina el lote anterior sin alterar las demás filas', () => {
  const rows = [{ articuloId: 'a', loteId: 'lote-a' }, { articuloId: 'b', loteId: 'lote-b' }];
  assert.deepEqual(updateSparePart(rows, 0, 'articuloId', 'c'), [
    { articuloId: 'c', loteId: '' }, { articuloId: 'b', loteId: 'lote-b' },
  ]);
  assert.equal(updateSparePart(rows, 0, 'almacenId', 'almacen')[0].loteId, 'lote-a');
});

test('cada lista empieza en la primera página al cambiar de recurso', () => {
  assert.equal(pageForResource({ resource: 'pendientes', page: 2 }, 'pendientes'), 2);
  assert.equal(pageForResource({ resource: 'pendientes', page: 2 }, 'todas'), 0);
});

test('la revisión requiere cambiar la fecha y hora visibles', () => {
  assert.equal(changedEstimate('2027-01-11T09:00', '2027-01-11T09:00'), false);
  assert.equal(changedEstimate('2027-01-11T09:01', '2027-01-11T09:00'), true);
  assert.equal(changedEstimate('2027-01-11T09:00', null), true);
});
