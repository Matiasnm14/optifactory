import { useCallback } from 'react';
import { api, useRequest } from './api.js';
import { formatOrderQuantity } from './order-detail.js';
import { Panel, Query } from './ui.jsx';

const blockers = {
  ESTADO_NO_FINALIZADO: 'La orden debe estar finalizada.',
  RESULTADO_NO_CONFIRMADO: 'Falta confirmar el resultado de producción.',
  UNIDADES_PENDIENTES: 'Hay unidades pendientes de revisión.',
  OBJETIVO_NO_DISPONIBLE: 'No consta la meta de unidades aceptadas.',
  JUSTIFICACION_REQUERIDA: 'Falta justificar la diferencia respecto de la meta.',
  RESERVAS_PENDIENTES: 'Resuelve las reservas vigentes en la gestión de materiales.',
  RESERVAS_FUERA_DE_ALCANCE: 'Coordina la revisión de las reservas fuera de tus áreas con el equipo autorizado.',
};

export function ClosingReviewSummary({ review, onReviewReservations }) {
  const { reservasPendientesVisibles, bloqueos } = review.controlCierre;
  const difference = review.diferenciaAceptadasExacta ?? review.diferenciaAceptadas;
  return <>
    <dl className="facts">
      <div><dt>Diferencia respecto de la meta</dt><dd>{formatOrderQuantity(difference, review.unidad)}</dd></div>
      <div><dt>Reservas pendientes en tus áreas</dt><dd>{reservasPendientesVisibles}</dd></div>
      {review.finalizacion?.motivo && <div><dt>Motivo de finalización</dt><dd>{review.finalizacion.motivo}</dd></div>}
      {review.justificacionVigente && <div><dt>Justificación vigente</dt><dd>{review.justificacionVigente.motivo}</dd></div>}
    </dl>
    {bloqueos.length === 0 ? <p>Controles de cierre completos.</p> : <ul>
      {bloqueos.map(code => <li key={code}>{blockers[code] ?? 'Hay un control pendiente de revisión.'}</li>)}
    </ul>}
    {reservasPendientesVisibles > 0 && <button onClick={onReviewReservations}>Ir a gestión de reservas</button>}
  </>;
}

export function OrderClosingReview({ orderId, onReviewReservations }) {
  const load = useCallback(signal => api(`/api/v1/ordenes-produccion/${orderId}/revision-final`, { signal }), [orderId]);
  const request = useRequest(load);
  return <Panel title="Revisión para el cierre" meta={
    <button onClick={request.refresh} disabled={request.pending}>Actualizar revisión</button>
  }>
    {request.pending ? <p role="status">Consultando los controles de cierre…</p> :
      <Query request={request} forbiddenMessage="Sin acceso a la revisión de cierre.">{review =>
        <ClosingReviewSummary review={review} onReviewReservations={onReviewReservations} />
      }</Query>}
  </Panel>;
}
