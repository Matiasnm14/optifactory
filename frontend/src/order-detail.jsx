import { useCallback } from 'react';
import { useRequest } from './api.js';
import { showDate, stateLabel } from './metrics.js';
import { formatOrderQuantity, loadOrderDetail } from './order-detail.js';
import { OrderResources } from './order-resources.jsx';
import { OrderHistory } from './order-history.jsx';
import { Badge, Empty, Heading, Notice, Panel, Query } from './ui.jsx';

const resultStatus = {
  SIN_OPERACION: 'Sin operación de consolidación',
  SIN_REPORTES: 'Sin reportes',
  PARCIAL: 'Avance parcial',
  CONFIRMADO: 'Resultado confirmado',
};
const calendarDate = new Intl.DateTimeFormat('es-BO', { dateStyle: 'medium', timeZone: 'UTC' });

function Facts({ entries }) {
  return <dl className="facts">
    {entries.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
  </dl>;
}

function OrderFacts({ order, area, product, version }) {
  return <Panel title="Datos generales" className="order-detail-panel">
    <Facts entries={[
      ['Estado', <Badge state={order.estado} />],
      ['Producto', product?.nombre || order.productoNombre || 'Sin datos'],
      ['Versión', version?.version ?? 'Sin datos'],
      ['Área', area?.nombre || 'Sin datos'],
      ['Prioridad', order.prioridad ? stateLabel(order.prioridad) : 'Sin prioridad'],
      ['Fecha objetivo', order.fechaObjetivo
        ? calendarDate.format(new Date(`${order.fechaObjetivo}T00:00:00Z`)) : 'Sin fecha'],
      ['Creada', showDate(order.creadoEn)],
    ]} />
  </Panel>;
}

function Schedule({ order, shift, timeZone }) {
  const hasSchedule = Boolean(order.inicioProgramado || order.finProgramado);
  const dateTime = new Intl.DateTimeFormat('es-BO', { dateStyle: 'medium', timeStyle: 'short', timeZone });
  return <Panel title="Programación vigente" meta={hasSchedule ? timeZone : undefined} className="order-detail-panel">
    {!hasSchedule && <Empty>Sin programar</Empty>}
    <Facts entries={[
      ['Línea', order.lineaNombre || (order.lineaId ? 'Sin datos' : 'Sin línea asignada')],
      ['Turno', shift?.nombre || (order.turnoId ? 'Sin datos' : 'Sin turno asignado')],
      ['Inicio programado', order.inicioProgramado ? dateTime.format(new Date(order.inicioProgramado)) : 'Sin fecha'],
      ['Fin programado', order.finProgramado ? dateTime.format(new Date(order.finProgramado)) : 'Sin fecha'],
    ]} />
  </Panel>;
}

function ProductionResult({ order, progress, unit }) {
  return <Panel title="Resultados de producción" className="order-detail-panel"
    meta={<Badge tone={progress.estado === 'CONFIRMADO' ? 'green' : progress.estado === 'PARCIAL' ? 'amber' : 'neutral'}>
      {resultStatus[progress.estado] ?? 'Sin datos'}
    </Badge>}>
    <Facts entries={[
      ['Meta de unidades aceptadas', formatOrderQuantity(progress.cantidadObjetivo ?? order.cantidadObjetivo, unit)],
      ['Procesadas', formatOrderQuantity(progress.procesadas, unit)],
      ['Aceptadas', formatOrderQuantity(progress.aceptadas, unit)],
      ['Rechazadas', formatOrderQuantity(progress.rechazadas, unit)],
      ['Pendientes de revisión', formatOrderQuantity(progress.pendientes, unit)],
      ['Aceptadas que faltan para la meta', formatOrderQuantity(progress.aceptadasFaltantes, unit)],
    ]} />
  </Panel>;
}

export function OrderDetail({ id }) {
  const load = useCallback(signal => loadOrderDetail(id, signal), [id]);
  const request = useRequest(load);
  const order = request.data?.order;
  return <>
    <Heading title={order?.codigo ? `Orden ${order.codigo}` : 'Detalle de orden'} description="Datos, programación y resultados"
      action={<a className="button" href="#produccion">Volver a órdenes</a>} />
    {request.error?.status === 404 ? <Notice error={request.error} /> :
      <Query request={request}>{data => <>
        <div className="order-detail-grid">
          <OrderFacts {...data} />
          <Schedule {...data} />
          <ProductionResult order={data.order} progress={data.progress} unit={data.product?.unidad} />
        </div>
        <OrderResources orderId={data.order.id} timeZone={data.timeZone} />
        <OrderHistory orderId={data.order.id} timeZone={data.timeZone} unit={data.product?.unidad} />
      </>}</Query>}
  </>;
}
