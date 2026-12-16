import assert from 'node:assert/strict';
import test from 'node:test';
import { renderToStaticMarkup as render } from 'react-dom/server';
import { formatOrderQuantity } from './order-detail.js';
import { CancelOrderAction, ClosingReviewContent, ClosingReviewSummary } from './order-closing-review.jsx';

test('muestra las reservas pendientes y enlaza con el flujo de liberación', () => {
  const html = render(<ClosingReviewSummary review={{
    diferenciaAceptadas: -5, unidad: 'kg', justificacionVigente: { motivo: 'Cinco unidades rechazadas' },
    controlCierre: { reservasPendientesVisibles: 2, bloqueos: ['RESERVAS_PENDIENTES', 'RESERVAS_FUERA_DE_ALCANCE'] },
  }} />);
  assert.match(html, /Reservas pendientes en tus áreas<\/dt><dd>2/);
  assert.match(html, /Ir a gestión de reservas/);
  assert.match(html, /fuera de tus áreas/);
  assert.match(html, /Cinco unidades rechazadas/);
  assert.doesNotMatch(html, /Controles de cierre completos/);
});

test('distingue una revisión incompleta con cero reservas de una lista para cerrar', () => {
  const renderReview = (diferenciaAceptadas, bloqueos) => render(<ClosingReviewSummary review={{
    diferenciaAceptadas, unidad: 'kg', controlCierre: { reservasPendientesVisibles: 0, bloqueos },
  }} />);
  const pending = renderReview(null, ['RESULTADO_NO_CONFIRMADO', 'UNIDADES_PENDIENTES']);
  assert.match(pending, /Sin datos/);
  assert.match(pending, /Falta confirmar el resultado/);
  assert.match(pending, /Hay unidades pendientes/);
  const complete = renderReview(0, []);
  assert.match(complete, /0 kg/);
  assert.match(complete, /Controles de cierre completos/);
  assert.doesNotMatch(complete, /Ir a gestión de reservas/);
});

test('usa la diferencia decimal exacta en la revisión', () => {
  const difference = '-9007199254740993.000123';
  const html = render(<ClosingReviewSummary review={{
    diferenciaAceptadas: Number(difference), diferenciaAceptadasExacta: difference, unidad: 'kg',
    controlCierre: { reservasPendientesVisibles: 0, bloqueos: ['JUSTIFICACION_REQUERIDA'] },
  }} />);
  assert.ok(html.includes(formatOrderQuantity(difference, 'kg')));
});

test('las cantidades visibles y el cierre cambian juntos al recibir una revisión corregida', () => {
  const order = { id: 'orden', cantidadObjetivoExacta: '100' };
  const review = {
    estadoOrden: 'FINALIZADA', estado: 'REQUIERE_JUSTIFICACION', unidad: 'ud', diferenciaAceptadas: -5,
    avance: { revision: 1, procesadas: 100, aceptadas: 95, rechazadas: 5, pendientes: 0, aceptadasFaltantes: 5 },
    controlCierre: { reservasPendientesVisibles: 0, bloqueos: ['JUSTIFICACION_REQUERIDA'] },
  };
  const before = render(<ClosingReviewContent order={order} review={review} />);
  assert.match(before, /Aceptadas<\/dt><dd>95 ud/);
  assert.match(before, /Rechazadas<\/dt><dd>5 ud/);
  assert.match(before, /Diferencia respecto de la meta<\/dt><dd>-5 ud/);
  assert.doesNotMatch(before, /Cerrar orden/);

  const corrected = {
    ...review, estado: 'SIN_DIFERENCIA', diferenciaAceptadas: 0,
    avance: { ...review.avance, aceptadas: 100, rechazadas: 0, aceptadasFaltantes: 0, ultimaCorreccionId: 'correccion' },
    controlCierre: { reservasPendientesVisibles: 0, bloqueos: [] },
  };
  const after = render(<ClosingReviewContent order={order} review={corrected} />);
  assert.match(after, /Aceptadas<\/dt><dd>100 ud/);
  assert.match(after, /Rechazadas<\/dt><dd>0 ud/);
  assert.match(after, /Diferencia respecto de la meta<\/dt><dd>0 ud/);
  assert.match(after, /Cerrar orden/);
  assert.doesNotMatch(after, /Aceptadas<\/dt><dd>95 ud/);
});

test('la ficha ofrece cancelar solo desde los cuatro estados permitidos', () => {
  for (const estado of ['BORRADOR', 'PROGRAMADA', 'EN_PRODUCCION', 'PAUSADA']) {
    assert.match(render(<CancelOrderAction order={{ estado }} />), /Cancelar orden/);
  }
  for (const estado of ['FINALIZADA', 'CERRADA', 'CANCELADA']) {
    assert.equal(render(<CancelOrderAction order={{ estado }} />), '');
  }
});
