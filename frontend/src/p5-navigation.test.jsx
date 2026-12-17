import test from 'node:test';
import assert from 'node:assert/strict';
import { operationalLinks } from './p5-navigation.js';

test('la navegación operativa ofrece simuladores según el rol', () => {
  assert.deepEqual(operationalLinks(null), []);
  const links = roles => operationalLinks({ roles }).map(l => l.href);
  assert.deepEqual(links(['OPERACION']), ['/alertas/']);
  assert.deepEqual(links(['RESPONSABLE_MANTENIMIENTO']), ['/alertas/', '/integracion/']);
  assert.deepEqual(links(['SUPERVISION_PRODUCCION']), ['/alertas/', '/integracion/ordenes/']);
});
