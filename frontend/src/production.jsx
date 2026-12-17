import { useState } from 'react';
import { ClosedOrderPermissions } from './order-corrections.jsx';
import { resources, useRequest, withOrderProgress } from './api.js';
import { amount, byId, completedOrder, formatNumber, formatPercent, formatPlannedQuantity, orderMetrics, totalsByUnit } from './metrics.js';
import { NewOrder } from './order-create.jsx';
import { OrderDetail } from './order-detail.jsx';
import { productionResources } from './summary.jsx';
import { Badge, Empty, Heading, Icon, PageCount, Panel, Progress, Query, Stats, Table } from './ui.jsx';

const loadProduction = async signal => withOrderProgress(await resources(['ordenes-produccion'],
  ['lineas', 'areas', ...productionResources.filter(key => key !== 'ordenes-produccion')], signal),
  signal, order => order.estado !== 'BORRADOR');

export function Production({ id, session }) {
  return id ? <OrderDetail key={id} id={id} session={session} /> : <ProductionList session={session} />;
}

function ProductionList({ session }) {
  const request = useRequest(loadProduction);
  const [create, setCreate] = useState(false);
  const [createdOrder, setCreatedOrder] = useState(null);
  const data = request.data;
  const orders = data ? orderMetrics(data).sort((a, b) => (a.codigo ?? '').localeCompare(b.codigo ?? '', 'es', { numeric: true })) : [];
  const totals = totalsByUnit(orders);
  const lines = byId(data?.lineas);
  return <>
    <Heading title="Órdenes de producción" description="Cantidades programadas y avance aceptado por orden."
      action={session?.roles.includes('SUPERVISION_PRODUCCION') && data &&
        <button className="primary" onClick={() => setCreate(true)}><Icon name="plus" /> Nueva orden</button>} />
    {session?.roles.includes('ADMIN') && <ClosedOrderPermissions />}
    {createdOrder && <div className="success split">
      <span role="status">Orden {createdOrder.codigo} creada como borrador.</span>
      <a href={`#produccion/${encodeURIComponent(createdOrder.id)}`}>Ver orden</a>
    </div>}
    <Query request={request}>{() => <>
      <Stats entries={[
        { label: 'Órdenes', value: formatNumber(orders.length), note: `${orders.filter(order => completedOrder.has(order.estado)).length} completadas` },
        { label: 'Cantidad programada', value: totals.length === 1 ? formatPlannedQuantity(totals[0].target) : '—', note: totals.length === 1 ? totals[0].unit : totals.length > 1 ? 'Consulta el desglose por unidad' : 'Sin metas registradas' },
        { label: 'Avance medido', value: totals.length === 1 ? formatPercent(totals[0].progress) : '—',
          note: totals[0]?.progress != null && totals.length === 1
            ? `${formatNumber(totals[0].accepted)} aceptadas${totals[0].complete ? '' : ' · cobertura parcial'}` : 'Órdenes con meta y producción registrada' },
      ]} />
      <Panel title="Avance sobre el total programado">
        {totals.length ? totals.map(total => <div className="production-chart" key={total.unit}>
          <div className="chart-caption"><strong>{total.unit}</strong><span>{formatPlannedQuantity(total.target)} programadas</span></div>
          <div className="production-bars">{orders.filter(order => (order.product?.unidad ?? 'Sin unidad registrada') === total.unit
            && amount(order.cantidadObjetivo) > 0).map(order => <a key={order.id} href={`#produccion/${order.id}`}
              style={{ flexGrow: order.cantidadObjetivo }} className="production-segment">
              <span className="code">{order.codigo || 'Orden sin código'}</span>
              {order.progress == null ? <div className="meter unmeasured" aria-label="Sin avance registrado" />
                : <Progress value={order.progress} label={order.codigo || 'Orden'} tone={order.estado === 'PAUSADA' ? 'amber' : ''} />}
              <small>{order.progress == null ? 'Sin avance' : formatPercent(order.progress)}</small>
            </a>)}</div>
        </div>) : <Empty>Las órdenes aún no tienen metas de producción registradas.</Empty>}
      </Panel>
      <Panel><Table caption="Órdenes de producción" rows={orders} empty="No hay órdenes de producción en tus áreas."
        headers={['Orden', 'Producto', 'Cantidad', 'Avance', 'Línea', 'Estado']}
        row={order => <tr key={order.id}>
          <td><a className="code" href={`#produccion/${order.id}`}>{order.codigo || 'Sin código'}</a></td>
          <td>{order.product?.nombre || 'Sin producto asociado'}</td>
          <td>{formatPlannedQuantity(order.cantidadObjetivoExacta ?? order.cantidadObjetivo)} {order.product?.unidad}</td>
          <td><div className="cell-progress"><Progress value={order.progress} label={order.codigo || 'Orden'} />
            {order.progress != null && <span>{formatNumber(order.accepted)} · {formatPercent(order.progress)}</span>}</div></td>
          <td>{order.lineaNombre || lines.get(order.lineaId)?.nombre || 'Sin línea asignada'}</td><td><Badge state={order.estado} /></td>
        </tr>} />
        <PageCount count={orders.length} unit="órdenes" />
      </Panel>
    </>}</Query>
    {create && data && <NewOrder data={data} close={() => setCreate(false)} saved={order => {
      setCreate(false);
      setCreatedOrder(order);
      request.refresh();
    }} />}
  </>;
}
