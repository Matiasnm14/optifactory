import { OrderMaterials } from './orderMaterials.jsx';
import { useState } from 'react';
import { post, resources, useRequest, withOrderProgress } from './api.js';
import { amount, byId, completedOrder, formatNumber, formatPercent, orderMetrics, showDate, totalsByUnit } from './metrics.js';
import { productionResources } from './summary.jsx';
import { Badge, Dialog, Empty, FormDialog, Heading, Icon, PageCount, Panel, Progress, Query, Select, Stats, Table } from './ui.jsx';

const loadProduction = async signal => withOrderProgress(await resources(['ordenes-produccion'],
  ['lineas', 'areas', ...productionResources.filter(key => key !== 'ordenes-produccion')], signal),
  signal, order => order.estado !== 'BORRADOR');

function NewOrder({ data, close, saved }) {
  const versions = data['versiones-producto'] ?? [];
  const products = byId(data.productos);
  const areas = (data.areas ?? []).filter(area => area.activo !== false);
  const activeVersions = versions.filter(version => products.get(version.productoId)?.activo !== false);
  const versionOptions = activeVersions.map(version => [version.id,
    `${products.get(version.productoId)?.nombre || products.get(version.productoId)?.codigo || 'Producto'} · v${version.version ?? '—'}`]);
  return <FormDialog title="Nueva orden de producción" close={close} onSaved={saved} submitLabel="Crear orden"
    onSave={form => post('ordenes-produccion', {
      versionId: form.get('version'), areaId: form.get('area'),
      cantidadObjetivo: Number(form.get('quantity')), fechaObjetivo: form.get('date'),
    })}>
    <Select name="version" label="Versión del producto" options={versionOptions} required />
    <Select name="area" label="Área de producción" options={areas.map(area => [area.id, area.nombre])} required />
    <label>Cantidad objetivo<input name="quantity" type="number" min="0.001" step="0.001" required /></label>
    <label>Fecha objetivo<input name="date" type="date" required /></label>
    {(!versionOptions.length || !areas.length) && <p className="muted">Para crear una orden necesitas un área activa y una versión de producto disponible.</p>}
  </FormDialog>;
}

export function Production({ id, session, navigate }) {
  const request = useRequest(loadProduction);
  const [create, setCreate] = useState(false);
  const [message, setMessage] = useState('');
  const data = request.data;
  const orders = data ? orderMetrics(data).sort((a, b) => (a.codigo ?? '').localeCompare(b.codigo ?? '', 'es', { numeric: true })) : [];
  const totals = totalsByUnit(orders);
  const lines = byId(data?.lineas);
  const detail = orders.find(order => order.id === id);
  return <>
    <Heading title="Órdenes de producción" description="Cantidades programadas y avance aceptado por orden."
      action={session?.roles.includes('SUPERVISION_PRODUCCION') && data &&
        <button className="primary" onClick={() => { setCreate(true); setMessage(''); }}><Icon name="plus" /> Nueva orden</button>} />
    {message && <p className="success" role="status">{message}</p>}
    <Query request={request}>{() => <>
      <Stats entries={[
        { label: 'Órdenes', value: formatNumber(orders.length), note: `${orders.filter(order => completedOrder.has(order.estado)).length} completadas` },
        { label: 'Cantidad programada', value: totals.length === 1 ? formatNumber(totals[0].target) : '—', note: totals.length === 1 ? totals[0].unit : totals.length > 1 ? 'Consulta el desglose por unidad' : 'Sin metas registradas' },
        { label: 'Avance medido', value: totals.length === 1 ? formatPercent(totals[0].progress) : '—',
          note: totals[0]?.progress != null && totals.length === 1
            ? `${formatNumber(totals[0].accepted)} aceptadas${totals[0].complete ? '' : ' · cobertura parcial'}` : 'Órdenes con meta y producción registrada' },
      ]} />
      <Panel title="Avance sobre el total programado">
        {totals.length ? totals.map(total => <div className="production-chart" key={total.unit}>
          <div className="chart-caption"><strong>{total.unit}</strong><span>{formatNumber(total.target)} programadas</span></div>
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
          <td>{formatNumber(order.cantidadObjetivo)} {order.product?.unidad}</td>
          <td><div className="cell-progress"><Progress value={order.progress} label={order.codigo || 'Orden'} />
            {order.progress != null && <span>{formatNumber(order.accepted)} · {formatPercent(order.progress)}</span>}</div></td>
          <td>{order.lineaNombre || lines.get(order.lineaId)?.nombre || 'Sin línea asignada'}</td><td><Badge state={order.estado} /></td>
        </tr>} />
        <PageCount count={orders.length} unit="órdenes" />
      </Panel>
    </>}</Query>
    {create && data && <NewOrder data={data} close={() => setCreate(false)} saved={order => {
      setCreate(false); setMessage(`Se creó la orden ${order.codigo}.`); request.refresh();
    }} />}
    {id && <Dialog title={detail?.codigo || 'Detalle de orden'} close={() => navigate('produccion')}>
      <Query request={request}>{() => detail ? <>
        <Badge state={detail.estado} />
        <dl className="facts">
          <div><dt>Producto</dt><dd>{detail.product?.nombre || 'Sin producto asociado'}</dd></div>
          <div><dt>Línea</dt><dd>{detail.lineaNombre || lines.get(detail.lineaId)?.nombre || 'Sin línea asignada'}</dd></div>
          <div><dt>Meta</dt><dd>{formatNumber(detail.cantidadObjetivo)} {detail.product?.unidad}</dd></div>
          <div><dt>Producción aceptada</dt><dd>{formatNumber(detail.accepted)} {detail.product?.unidad}</dd></div>
          <div><dt>Fecha objetivo</dt><dd>{detail.fechaObjetivo || 'Sin fecha'}</dd></div>
          <div><dt>Creada</dt><dd>{showDate(detail.creadoEn)}</dd></div>
        </dl><Progress value={detail.progress} label={detail.codigo || 'Orden'} />
        {session?.roles.includes('SUPERVISION_PRODUCCION') && <OrderMaterials key={id} orderId={id} state={detail.estado} />}
        <p className="decision"><a className="button" href={`/ordenes-produccion/${detail.id}`}>Gestionar orden</a></p>
      </> : <Empty>Esta orden no está disponible en tus áreas.</Empty>}</Query>
    </Dialog>}
  </>;
}
