import { useCallback, useState } from 'react';
import { api, post, put, useRequest } from './api.js';
import { formatOrderQuantity } from './order-detail.js';
import { ProductionQuantities } from './order-production-result.jsx';
import { Dialog, FormDialog, Panel, Query } from './ui.jsx';

const cancelable = new Set(['BORRADOR', 'PROGRAMADA', 'EN_PRODUCCION', 'PAUSADA']);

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

function useFinalReview(orderId) {
  const load = useCallback(signal => api(`/api/v1/ordenes-produccion/${orderId}/revision-final`, { signal }), [orderId]);
  return useRequest(load);
}

function Reason() {
  return <label>Motivo<textarea name="motivo" required maxLength={2000} rows={3} /></label>;
}

function ClosingActions({ orderId, review, onChanged }) {
  const [action, setAction] = useState(null);
  const close = () => setAction(null);
  const revision = {
    revisionEsperada: review.avance.revision,
    ultimaCorreccionIdEsperada: review.avance.ultimaCorreccionId ?? null,
  };
  const canJustify = ['REQUIERE_JUSTIFICACION', 'JUSTIFICADA'].includes(review.estado);
  return <>
    {canJustify && <button onClick={() => setAction('justify')}>
      {review.justificacionVigente ? 'Actualizar justificación' : 'Justificar diferencia'}
    </button>}
    {review.controlCierre.bloqueos.length === 0 && <button className="primary" onClick={() => setAction('close')}>
      Cerrar orden
    </button>}
    {action === 'close' && <FormDialog title="Cerrar orden" submitLabel="Confirmar cierre" close={close}
      onSave={() => post(`ordenes-produccion/${orderId}/cerrar`, {
        ...revision, justificacionIdEsperada: review.justificacionVigente?.id ?? null,
      })} onSaved={() => { close(); onChanged(); }}>
      <p>Se guardará el resultado revisado y la orden pasará a Cerrada.</p>
    </FormDialog>}
    {action === 'justify' && <FormDialog title="Justificar diferencia" close={close} onSave={form =>
      put(`ordenes-produccion/${orderId}/revision-final/justificacion`, {
        ...revision, justificacionAnteriorId: review.justificacionVigente?.id ?? null, motivo: form.get('motivo'),
      })} onSaved={() => { close(); onChanged(); }}><Reason /></FormDialog>}
  </>;
}

export function ClosingReviewContent({ order, review, onReviewReservations, onChanged }) {
  return <>
    <ProductionQuantities progress={review.avance} target={order.cantidadObjetivoExacta} unit={review.unidad} />
    <ClosingReviewSummary review={review} onReviewReservations={onReviewReservations} />
    {review.estadoOrden === 'FINALIZADA' && <ClosingActions orderId={order.id} review={review} onChanged={onChanged} />}
  </>;
}

export function OrderClosingReview({ order, onReviewReservations, onChanged }) {
  const request = useFinalReview(order.id);
  return <Panel title="Revisión para el cierre" className="order-detail-panel" meta={
    <button onClick={request.refresh} disabled={request.pending}>Actualizar revisión</button>
  }>
    {request.pending ? <p role="status">Actualizando el resultado y los controles de cierre…</p> :
      <Query request={request} forbiddenMessage="Sin acceso a la revisión de cierre.">{review =>
        <ClosingReviewContent order={order} review={review} onReviewReservations={onReviewReservations} onChanged={onChanged} />
      }</Query>}
  </Panel>;
}

export function CancelOrderAction({ order, onChanged }) {
  const [open, setOpen] = useState(false);
  if (!cancelable.has(order.estado)) return null;
  return <>
    <button onClick={() => setOpen(true)}>Cancelar orden</button>
    {open && <CancelOrderDialog order={order} close={() => setOpen(false)} onChanged={onChanged} />}
  </>;
}

function CancelOrderDialog({ order, close, onChanged }) {
  const request = useFinalReview(order.id);
  const review = request.data;
  if (!review || review.estadoOrden !== order.estado) {
    return <Dialog title="Cancelar orden" close={close}>
      <Query request={request}>{() => <>
        <p>El estado de la orden cambió.</p>
        <button onClick={() => { close(); onChanged(); }}>Actualizar orden</button>
      </>}</Query>
    </Dialog>;
  }
  const { reservasPendientesVisibles, bloqueos } = review.controlCierre;
  return <FormDialog title="Cancelar orden" submitLabel="Confirmar cancelación" close={close}
    onSave={form => post(`ordenes-produccion/${order.id}/cancelar`, {
      estadoEsperado: review.estadoOrden, revisionEjecucionEsperada: review.revisionEjecucion,
      revisionProgramacionEsperada: review.revisionProgramacion, motivo: form.get('motivo'),
    })} onSaved={() => { close(); onChanged(); }}>
    <p>Los avances registrados se conservarán.</p>
    {reservasPendientesVisibles > 0 && <p>Reservas pendientes en tus áreas {reservasPendientesVisibles}. Podrás liberarlas después.</p>}
    {bloqueos.includes('RESERVAS_FUERA_DE_ALCANCE') && <p>Hay reservas pendientes que debe gestionar otro equipo autorizado.</p>}
    <Reason />
  </FormDialog>;
}
