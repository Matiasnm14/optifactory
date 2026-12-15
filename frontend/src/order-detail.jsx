import { useCallback, useRef, useState } from 'react';
import { useRequest } from './api.js';
import { stateLabel } from './metrics.js';
import {
  formatOrderDate, formatOrderQuantity, loadOrder, loadOrderCatalogs, loadOrderProgress, loadOrderShift, loadOrderTimeZone,
} from './order-detail.js';
import { OrderResources } from './order-resources.jsx';
import { OrderHistory } from './order-history.jsx';
import { CancelOrderAction, OrderClosingReview } from './order-closing-review.jsx';
import { OrderMaterials } from './orderMaterials.jsx';
import { Badge, Empty, Heading, Notice, Panel, Query } from './ui.jsx';

const resultStatus = {
  SIN_OPERACION: 'Sin operación de consolidación',
  SIN_REPORTES: 'Sin reportes',
  PARCIAL: 'Avance parcial',
  CONFIRMADO: 'Resultado confirmado',
};
const calendarDate = new Intl.DateTimeFormat('es-BO', { dateStyle: 'medium', timeZone: 'UTC' });
const timestamp = { dateStyle: 'medium', timeStyle: 'short' };

function Facts({ entries }) {
  return <dl className="facts">
    {entries.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
  </dl>;
}

function OrderFacts({ order, catalogs, timeZone }) {
  const { area, product, version } = catalogs.data ?? {};
  return <Panel title="Datos generales" className="order-detail-panel">
    {catalogs.error && <Notice error={catalogs.error} retry={catalogs.refresh} />}
    <Facts entries={[
      ['Estado', order.estado ? <Badge state={order.estado} /> : 'Sin datos'],
      ['Producto', product?.nombre || order.productoNombre || 'Sin datos'],
      ['Versión', version?.version ?? 'Sin datos'],
      ['Área', area?.nombre || 'Sin datos'],
      ['Prioridad', order.prioridad ? stateLabel(order.prioridad) : 'Sin prioridad'],
      ['Fecha objetivo', formatOrderDate(`${order.fechaObjetivo}T00:00:00Z`, calendarDate)],
      ['Creada', formatOrderDate(order.creadoEn, new Intl.DateTimeFormat('es-BO', { ...timestamp, timeZone }))],
    ]} />
  </Panel>;
}

function Schedule({ order, timeZone, zone, shift }) {
  const hasSchedule = Boolean(order.inicioProgramado || order.finProgramado);
  const dateTime = new Intl.DateTimeFormat('es-BO', { ...timestamp, timeZone });
  return <Panel title="Programación vigente" meta={hasSchedule ? timeZone : undefined} className="order-detail-panel">
    {zone.error && <Notice retry={zone.refresh} tone="amber">
      No se pudo consultar la zona horaria de planta. Las fechas se muestran en UTC.
    </Notice>}
    {shift.error && <Notice error={shift.error} retry={shift.refresh} />}
    {!hasSchedule && <Empty>Sin programar</Empty>}
    <Facts entries={[
      ['Línea', order.lineaNombre || (order.lineaId ? 'Sin datos' : 'Sin línea asignada')],
      ['Turno', shift.data?.nombre || (order.turnoId ? 'Sin datos' : 'Sin turno asignado')],
      ['Inicio programado', formatOrderDate(order.inicioProgramado, dateTime)],
      ['Fin programado', formatOrderDate(order.finProgramado, dateTime)],
    ]} />
  </Panel>;
}

function ProductionResult({ order, progressRequest, unit }) {
  const progress = progressRequest.data;
  const target = order.cantidadObjetivoExacta ?? progress?.cantidadObjetivo ?? order.cantidadObjetivo;
  return <Panel title="Resultados de producción" className="order-detail-panel"
    meta={progress && <Badge tone={progress.estado === 'CONFIRMADO' ? 'green' : progress.estado === 'PARCIAL' ? 'amber' : 'neutral'}>
      {resultStatus[progress.estado] ?? 'Sin datos'}
    </Badge>}>
    <Facts entries={[[ 'Meta de unidades aceptadas', formatOrderQuantity(target, unit) ]]} />
    <Query request={progressRequest} forbiddenMessage="Sin acceso a esta sección.">{progress => <Facts entries={[
      ['Procesadas', formatOrderQuantity(progress.procesadas, unit)],
      ['Aceptadas', formatOrderQuantity(progress.aceptadas, unit)],
      ['Rechazadas', formatOrderQuantity(progress.rechazadas, unit)],
      ['Pendientes de revisión', formatOrderQuantity(progress.pendientes, unit)],
      ['Aceptadas que faltan para la meta', formatOrderQuantity(progress.aceptadasFaltantes, unit)],
    ]} />}</Query>
  </Panel>;
}

function AuthorizedOrderDetail({ order, canManageMaterials, onChanged }) {
  const { id, versionId, areaId, turnoId } = order;
  const catalogs = useRequest(useCallback(signal => loadOrderCatalogs(versionId, areaId, signal), [versionId, areaId]));
  const shift = useRequest(useCallback(signal => loadOrderShift(turnoId, signal), [turnoId]));
  const progress = useRequest(useCallback(signal => loadOrderProgress(id, signal), [id]));
  const zone = useRequest(loadOrderTimeZone);
  const [reservationsVersion, setReservationsVersion] = useState(0);
  const materials = useRef(null);
  const timeZone = zone.data?.zonaHoraria ?? 'UTC';
  const unit = catalogs.data?.product?.unidad;
  return <>
    <div className="order-detail-grid">
      <OrderFacts order={order} catalogs={catalogs} timeZone={timeZone} />
      <Schedule order={order} shift={shift} zone={zone} timeZone={timeZone} />
      <ProductionResult order={order} progressRequest={progress} unit={unit} />
    </div>
    {canManageMaterials && <CancelOrderAction order={order} onChanged={onChanged} />}
    {canManageMaterials && order.estado === 'FINALIZADA' && <OrderClosingReview key={reservationsVersion} orderId={id}
      onChanged={onChanged} onReviewReservations={() => materials.current?.focus()} />}
    <OrderResources orderId={id} timeZone={timeZone} reservationsVersion={reservationsVersion} />
    {canManageMaterials && <div ref={materials} tabIndex={-1}>
      <Panel title="Gestión de materiales y reservas">
        <OrderMaterials orderId={id} state={order.estado}
          onReservationsChanged={() => setReservationsVersion(version => version + 1)} />
      </Panel>
    </div>}
    <OrderHistory orderId={id} timeZone={timeZone} unit={unit} />
  </>;
}

export function OrderDetail({ id, session }) {
  const load = useCallback(signal => loadOrder(id, signal), [id]);
  const request = useRequest(load);
  const [detailVersion, setDetailVersion] = useState(0);
  const refreshDetail = () => {
    request.refresh();
    setDetailVersion(version => version + 1);
  };
  const order = request.data;
  const identifier = order?.codigo || order?.id;
  return <>
    <Heading title={identifier ? `Orden ${identifier}` : 'Detalle de orden'} description="Datos, programación y resultados"
      action={<a className="button" href="#produccion">Volver a órdenes</a>} />
    {request.error?.status === 404 ? <Notice error={request.error} /> :
      <Query request={request}>{order => <AuthorizedOrderDetail key={`${order.id}:${order.estado}:${detailVersion}`} order={order}
        onChanged={refreshDetail}
        canManageMaterials={session?.roles.includes('SUPERVISION_PRODUCCION')} />}</Query>}
  </>;
}
