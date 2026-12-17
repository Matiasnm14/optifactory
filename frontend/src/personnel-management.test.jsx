import test from 'node:test';
import assert from 'node:assert/strict';
import React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { PersonnelManagement } from './personnel-management.jsx';

const data = { personas: [{ id: '1', identificacion: 'CI-1', nombre: 'Ana', activo: true }], areas: [] };
const view = roles => renderToStaticMarkup(<PersonnelManagement data={data} session={{ roles }} refresh={() => {}} />);

test('Personal puede crear personas y Supervisión solo consulta la lista', () => {
  assert.match(view(['PERSONAL']), /Registrar persona/);
  assert.doesNotMatch(view(['SUPERVISION_PRODUCCION']), /Registrar persona/);
  assert.match(view(['SUPERVISION_PRODUCCION']), /Ana/);
  assert.equal(view(['OPERACION']), '');
});

test('se informa la falta de permiso en lugar de una lista vacía', () => {
  const html = renderToStaticMarkup(<PersonnelManagement data={{ personas: null }} session={{ roles: ['PERSONAL'] }} refresh={() => {}} />);
  assert.match(html, /No tenés acceso al listado/);
});
