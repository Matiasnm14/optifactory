import test from 'node:test';
import assert from 'node:assert/strict';
import React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { canResume, SafetyEnvironment } from './safety-environment.jsx';

test('la navegación de ambiente solo se ofrece al rol autorizado', () => {
  const view = roles => renderToStaticMarkup(<SafetyEnvironment session={{ roles }} />);
  assert.match(view(['OPERACION']), /Reportar condición insegura/);
  assert.doesNotMatch(view(['OPERACION']), />Ambiente<\/button>/);
  assert.match(view(['AMBIENTE']), />Ambiente<\/button>/);
});

test('solo ofrece reanudar suspensiones que no tienen reanudación en el historial', () => {
  const suspension = { tipo: 'ACTIVIDAD_SUSPENDIDA', registroId: 'a' };
  assert.equal(canResume([suspension], suspension), true);
  assert.equal(canResume([suspension, { tipo: 'REANUDACION_AUTORIZADA', registroId: 'b' }], suspension), true);
  assert.equal(canResume([suspension, { tipo: 'REANUDACION_AUTORIZADA', registroId: 'a' }], suspension), false);
  assert.equal(canResume([], { tipo: 'ACCION_ASIGNADA' }), false);
});
