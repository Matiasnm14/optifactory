import test from 'node:test';
import assert from 'node:assert/strict';
import { renderToStaticMarkup as render } from 'react-dom/server';
import { Preventive, currentWindowResult, planBody, readCounters, windowBody } from './preventive.jsx';
import { approvalBlocks } from './service-return.jsx';

test('los planes separan contador y tiempo sin redondear la lectura', () => {
  const form = new URLSearchParams({ maquinaId: 'a', actividades: ' Limpieza ', tipoVencimiento: 'CONTADOR',
    lecturaBase: '1.0000000000000001', contador: 'Horas', frecuenciaUso: '5', fechaBase: '2026-05-14T08:10', frecuenciaTiempo: '1 day' });
  assert.equal(planBody(form).fechaBase, undefined);
  assert.equal(readCounters('{"lecturaBase":1.0000000000000001}').lecturaBase, planBody(form).lecturaBase);
  form.set('tipoVencimiento', 'FECHA');
  assert.equal(planBody(form).contador, undefined);
  assert.equal(planBody(form).activo, false);
});

test('las ventanas requieren fin posterior y convierten la hora local a un instante', () => {
  const form = new URLSearchParams({ desde: '2026-01-10T09:00', hasta: '2026-01-10T08:00' });
  assert.throws(() => windowBody(form), /posterior/);
  form.set('hasta', '2026-01-10T10:00');
  assert.equal(windowBody(form).inicioIndisponibilidad, new Date(2026, 0, 10, 9).toISOString());
});

test('descarta una respuesta de ventanas si el intervalo cambió durante la consulta', async () => {
  const version = { current: 1 };
  let complete;
  const pending = currentWindowResult(version, 1, () => new Promise(resolve => { complete = resolve; }));
  version.current++;
  complete([{ revisionId: 'anterior' }]);
  assert.equal(await pending, null);
  assert.deepEqual(await currentWindowResult(version, 2, async () => [{ revisionId: 'actual' }]), [{ revisionId: 'actual' }]);
});

test('supervisión puede consultar ventanas y no gestionar planes', () => {
  const html = render(<Preventive data={{}} maintain={false} />);
  assert.match(html, /Consultar ventanas/);
  assert.doesNotMatch(html, /Nuevo plan|Evaluar vencimientos/);
});

test('las revisiones completadas mantienen su resultado sin acciones de edición', () => {
  const html = render(<Preventive maintain data={{ 'revisiones-preventivas': [{ id: 'r', estado: 'COMPLETADA', resultado: 'Listo' }] }} />);
  assert.match(html, /Listo/);
  assert.doesNotMatch(html, /Programar ventana|Completar revisión/);
});

test('retorno distingue las restricciones de seguridad y los controles no aplicables', () => {
  const detail = { sinCondicionesPendientes: true, verificaciones: [{ resultado: 'NO_APLICA', justificacion: 'Sin motor' }] };
  assert.deepEqual(approvalBlocks(detail, { motivo: 'EVALUACION_PENDIENTE' }), []);
  assert.equal(approvalBlocks(detail, { motivo: 'SUSPENSION_SEGURIDAD' }).length, 1);
  detail.verificaciones[0].justificacion = '';
  assert.equal(approvalBlocks(detail, {}).length, 1);
  detail.sinCondicionesPendientes = false;
  assert.equal(approvalBlocks(detail, {}).length, 2);
});
