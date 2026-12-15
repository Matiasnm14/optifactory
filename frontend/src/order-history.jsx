import { stateLabel } from './metrics.js';
import { formatOrderDate, formatOrderQuantity } from './order-detail.js';
import { OrderPagedTable } from './order-paged-table.jsx';

const eventLabels = {
  CREAR: 'Creación de la orden',
  PROGRAMACION_CONFIRMADA: 'Programación confirmada',
  ORDEN_REPROGRAMADA: 'Orden reprogramada',
  INICIAR: 'Inicio de producción',
  PAUSAR: 'Pausa de producción',
  REANUDAR: 'Reanudación de producción',
  FINALIZAR: 'Finalización de producción',
  CERRAR: 'Cierre de orden',
  CANCELAR: 'Cancelación de orden',
  REPORTE_PARCIAL: 'Reporte parcial',
  RESULTADO_FINAL: 'Resultado final confirmado',
  JUSTIFICAR_RESULTADO_FINAL: 'Justificación del resultado final',
  CORREGIR_RESULTADO: 'Corrección del reporte global',
};
const quantities = [['Procesadas', 'procesadas'], ['Aceptadas', 'aceptadas'],
  ['Rechazadas', 'rechazadas'], ['Pendientes', 'pendientes']];

function ScheduleSummary({ value, date }) {
  const range = value.inicioProgramado || value.finProgramado
    ? `${date(value.inicioProgramado)} a ${date(value.finProgramado)}` : null;
  return [value.linea, value.turno, range].filter(Boolean).join(' · ') || 'Sin datos de programación';
}

function QuantitySummary({ value, unit }) {
  return quantities.map(([label, key]) => `${label} ${formatOrderQuantity(value?.[key], unit)}`).join(' · ');
}

function EventDetail({ event, date, unit }) {
  const { tipo, detalle, estadoAnterior, estadoNuevo } = event;
  if (tipo === 'PROGRAMACION_CONFIRMADA' || tipo === 'ORDEN_REPROGRAMADA') {
    return <>
      {tipo === 'ORDEN_REPROGRAMADA' && <div>Antes: <ScheduleSummary value={detalle?.anterior ?? {}} date={date} /></div>}
      <div>Programación: <ScheduleSummary value={detalle?.nuevo ?? {}} date={date} /></div>
    </>;
  }
  if (tipo === 'CORREGIR_RESULTADO') {
    return <>
      {detalle?.revisionReporte != null && <div>Reporte {detalle.revisionReporte}</div>}
      <div>Antes: <QuantitySummary value={detalle?.anterior} unit={unit} /></div>
      <div>Después: <QuantitySummary value={detalle?.nuevo} unit={unit} /></div>
    </>;
  }
  if (tipo === 'REPORTE_PARCIAL' || tipo === 'RESULTADO_FINAL') {
    return <>
      {detalle?.revision != null && <div>Reporte {detalle.revision}</div>}
      <div><QuantitySummary value={detalle} unit={unit} /></div>
      {detalle?.descripcion && <div>{detalle.descripcion}</div>}
    </>;
  }
  if (tipo === 'JUSTIFICAR_RESULTADO_FINAL') {
    return <div>Meta {formatOrderQuantity(detalle?.cantidadObjetivo, unit)} · Aceptadas {formatOrderQuantity(detalle?.aceptadas, unit)}</div>;
  }
  if (tipo === 'CERRAR') {
    return <>
      <div>{stateLabel(estadoAnterior)} → {stateLabel(estadoNuevo)}</div>
      <div>Meta {formatOrderQuantity(detalle?.cantidadObjetivo, detalle?.unidad)} · <QuantitySummary value={detalle} unit={detalle?.unidad} /></div>
    </>;
  }
  if (tipo === 'CANCELAR') {
    return <>
      <div>{stateLabel(estadoAnterior)} → {stateLabel(estadoNuevo)}</div>
      {detalle?.reservasPendientesIds?.length > 0 && <div>Reservas de tus áreas pendientes al cancelar {detalle.reservasPendientesIds.length}</div>}
    </>;
  }
  if (estadoAnterior && estadoNuevo) return `${stateLabel(estadoAnterior)} → ${stateLabel(estadoNuevo)}`;
  return estadoNuevo ? stateLabel(estadoNuevo) : '—';
}

export function OrderHistory({ orderId, timeZone, unit }) {
  const formatter = new Intl.DateTimeFormat('es-BO', { dateStyle: 'medium', timeStyle: 'short', timeZone });
  const date = value => formatOrderDate(value, formatter);
  return <OrderPagedTable orderId={orderId} resource="historial" title="Historial de la orden"
    empty="No hay eventos registrados para esta orden."
    headers={['Fecha', 'Evento', 'Responsable', 'Motivo', 'Detalle']}
    rowKey={event => `${event.fuente}:${event.id}`} row={event => <>
      <td>{date(event.ocurridoEn)}</td>
      <td>{eventLabels[event.tipo] ?? stateLabel(event.tipo)}</td>
      <td>{event.responsableNombre || 'Sin registro'}</td>
      <td>{event.motivo || '—'}</td>
      <td><EventDetail event={event} date={date} unit={unit} /></td>
    </>} />;
}
