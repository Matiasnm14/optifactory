import test from 'node:test';
import assert from 'node:assert/strict';
import { renderToStaticMarkup as render } from 'react-dom/server';
import { RoleManagement } from './role-management.jsx';
import { indicatorQuery, Metric, OperationIndicators } from './operation-indicators.jsx';

test('las vistas administrativas y de indicadores no se habilitan a roles ajenos', () => {
  assert.match(render(<RoleManagement session={{ roles: ['OPERACION'] }} />), /no tiene acceso/);
  assert.match(render(<OperationIndicators session={{ roles: ['OPERACION'] }} />), /no tiene acceso/);
});

test('los indicadores distinguen cero, ausencia y cobertura parcial', () => {
  assert.match(render(<Metric title="Plan" metric={{ valor: '0', unidad: 'kg', cobertura: 'COMPLETA', motivos: [] }} />), /0 kg · Completa/);
  assert.match(render(<Metric title="Real" metric={{ valor: null, cobertura: 'SIN_DATOS', motivos: [] }} />), /Sin dato · Sin datos/);
  assert.match(render(<Metric title="Real" metric={{ valor: '1.0000000000000001', cobertura: 'PARCIAL', motivos: ['REPORTE_AUSENTE'] }} />), /1\.0000000000000001.*Parcial/);
});

test('el intervalo de indicadores debe tener línea y fin posterior', () => {
  const invalid = new URLSearchParams('lineaId=x&desde=2026-01-02T10:00&hasta=2026-01-02T10:00');
  assert.throws(() => indicatorQuery(invalid), /período válido/);
  invalid.set('hasta', '2026-01-02T11:00');
  const query = indicatorQuery(invalid);
  assert.equal(query.lineaId, 'x');
  assert.equal(new Date(query.hasta) - new Date(query.desde), 3600000);
});
