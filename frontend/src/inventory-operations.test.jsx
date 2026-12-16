import assert from 'node:assert/strict';
import test from 'node:test';
import { inventoryQuantity } from './inventory-operations.jsx';

test('distingue el saldo cero de un saldo sin verificar y conserva fracciones', () => {
  assert.equal(inventoryQuantity(null), 'Sin verificar');
  assert.equal(inventoryQuantity(undefined), 'Sin verificar');
  assert.equal(inventoryQuantity(0), '0');
  assert.equal(inventoryQuantity('0.000123'), '0,000123');
});
