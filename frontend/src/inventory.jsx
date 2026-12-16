import { ReservationActions } from './orderMaterials.jsx';
import { Replenishment } from './replenishment.jsx';
import { Movements, Receipts, Stock } from './inventory-operations.jsx';
import { useState } from 'react';
import { post, resources, useRequest } from './api.js';
import { byId, completedOrder, formatNumber, groupBy, lotLabel, sum } from './metrics.js';
import { Badge, Empty, FormDialog, Heading, Icon, PageCount, Panel, Progress, Query, Select, Stats, Table } from './ui.jsx';

const loadInventory = signal => resources(['articulos', 'reservas-materiales', 'almacenes'],
  ['movimientos-inventario', 'ordenes-produccion', 'lotes'], signal);
const open = new Set(['ACTIVA', 'RESERVADA']);

function NewReservation({ data, close, saved }) {
  const [articleId, setArticleId] = useState('');
  const articles = data.articulos.filter(item => item.activo !== false);
  const article = articles.find(item => item.id === articleId);
  const stores = data.almacenes.filter(item => item.activo !== false);
  const uuid = '[0-9A-Fa-f]{8}[-][0-9A-Fa-f]{4}[-][0-9A-Fa-f]{4}[-][0-9A-Fa-f]{4}[-][0-9A-Fa-f]{12}';
  return <FormDialog title="Nueva reserva de material" close={close} onSaved={saved} submitLabel="Crear reserva"
    onSave={form => post('reservas-materiales', {
      ordenId: form.get('order'), articuloId: articleId, almacenId: form.get('store'),
      loteId: form.get('lot') || null, cantidad: Number(form.get('quantity')), estado: 'ACTIVA',
    })}>
    {data['ordenes-produccion'] ? <Select name="order" label="Orden de producción" required
      options={data['ordenes-produccion'].filter(item => !completedOrder.has(item.estado) && item.estado !== 'CANCELADA')
        .map(item => [item.id, item.codigo || item.id])} />
      : <label>ID de la orden<input name="order" required pattern={uuid} /></label>}
    <Select label="Material" value={articleId} onChange={event => setArticleId(event.target.value)} required
      options={articles.map(item => [item.id, item.nombre || item.codigo])} />
    <Select label="Almacén" name="store" required options={stores.map(item => [item.id, item.nombre])} />
    {article && (data.lotes ? <Select key={articleId} label="Lote" name="lot" required={article.requiereLote}
      placeholder={article.requiereLote ? 'Selecciona un lote' : 'Sin lote'}
      options={data.lotes.filter(item => item.articuloId === articleId).map(item => [item.id, lotLabel(item)])} />
      : <label>ID del lote<input key={articleId} name="lot" required={article.requiereLote} pattern={uuid} /></label>)}
    <label>Cantidad{article?.unidad && ` (${article.unidad})`}<input name="quantity" type="number" min="0.001" step="0.001" required /></label>
  </FormDialog>;
}

export function Inventory({ session }) {
  const request = useRequest(loadInventory);
  const [create, setCreate] = useState(false);
  const [message, setMessage] = useState('');
  const [inventoryVersion, setInventoryVersion] = useState(0);
  return <>
    <Heading title="Materiales y reservas" description="Materiales registrados, movimientos y reservas de producción."
      action={request.data && session?.roles.includes('INVENTARIO') &&
        <button className="primary" onClick={() => { setCreate(true); setMessage(''); }}><Icon name="plus" /> Nueva reserva</button>} />
    {message && <p role="status" className="success">{message}</p>}
    <Query request={request}>{data => {
      const articles = byId(data.articulos);
      const stores = byId(data.almacenes);
      const orders = byId(data['ordenes-produccion']);
      const reservations = data['reservas-materiales'];
      const current = reservations.filter(item => open.has(item.estado));
      const byArticle = groupBy(current, 'articuloId');
      const movements = groupBy(data['movimientos-inventario'], 'articuloId');
      const units = groupBy(current.map(item => ({ ...item, unit: articles.get(item.articuloId)?.unidad || 'Sin unidad' })), 'unit');
      return <>
        <Stats entries={[
          { label: 'Materiales', value: formatNumber(articles.size), note: 'En el catálogo autorizado' },
          { label: 'Reservas activas', value: formatNumber(current.length), note: `${reservations.length} registradas` },
          { label: 'Almacenes', value: formatNumber([...stores.values()].filter(item => item.activo !== false).length), note: 'Activos' },
        ]} />
        {session?.roles.includes('INVENTARIO') && <Replenishment articles={articles} orders={orders}
          canListOrders={Boolean(data['ordenes-produccion'])} />}
        {session?.roles.includes('INVENTARIO') && <>
          <Stock articles={data.articulos} stores={data.almacenes} lots={data.lotes ?? []} version={inventoryVersion} />
          <Movements articles={data.articulos} stores={data.almacenes} lots={data.lotes ?? []}
            movements={data['movimientos-inventario'] ?? []} session={session}
            onChanged={() => { setInventoryVersion(n => n + 1); request.refresh(); }} />
          <Receipts articles={data.articulos} stores={data.almacenes} lots={data.lotes ?? []}
            movements={data['movimientos-inventario'] ?? []} session={session}
            onChanged={() => { setInventoryVersion(n => n + 1); request.refresh(); }} />
        </>}
        <Panel title="Material reservado por unidad">
          {units.size ? [...units].map(([unit, items]) => {
            const total = sum(items, 'cantidad');
            return <div className="production-chart" key={unit}>
              <div className="chart-caption"><strong>{unit}</strong><span>{formatNumber(total)} reservadas</span></div>
              <div className="bar-list">{[...groupBy(items, 'articuloId')].map(([articleId, rows]) => {
                const article = articles.get(articleId)?.nombre || 'Material sin nombre';
                const quantity = sum(rows, 'cantidad');
                return <div key={articleId}><strong>{article}</strong><Progress value={total > 0 ? quantity / total * 100 : null}
                  label={`${article} · participación de la reserva`} tone="amber" /><span>{formatNumber(quantity)}</span></div>;
              })}</div>
            </div>;
          }) : <Empty>No hay cantidades reservadas en estado activo.</Empty>}
        </Panel>
        <Panel title="Materiales"><Table caption="Materiales y reservas" headers={['Material', 'Unidad', 'Reservado', 'Movimientos', 'Estado']}
          rows={data.articulos} empty="No hay materiales registrados." row={item => <tr key={item.id}>
            <td><strong>{item.nombre || 'Material sin nombre'}</strong><small className="code block">{item.codigo}</small></td>
            <td>{item.unidad || '—'}</td><td>{formatNumber(sum(byArticle.get(item.id) || [], 'cantidad'))}</td>
            <td>{data['movimientos-inventario'] ? formatNumber(movements.get(item.id)?.length ?? 0) : '—'}</td>
            <td><Badge tone={item.activo === false ? 'neutral' : 'green'}>{item.activo === false ? 'Inactivo' : 'Activo'}</Badge></td>
          </tr>} /><PageCount count={articles.size} unit="materiales" /></Panel>
        <Panel title="Reservas"><Table caption="Historial de reservas" headers={['Material', 'Orden', 'Almacén', 'Cantidad', 'Estado', 'Acciones']}
          rows={reservations} empty="Aún no hay reservas registradas." row={item => <tr key={item.id}>
            <td>{articles.get(item.articuloId)?.nombre || 'Material sin nombre'}</td>
            <td>{orders.has(item.ordenId) ? <a href={`#produccion/${item.ordenId}`}>{orders.get(item.ordenId).codigo || 'Ver orden'}</a> : item.ordenId || '—'}</td>
            <td>{item.almacenNombre || stores.get(item.almacenId)?.nombre || item.almacenId || '—'}
              {item.loteId && <small className="block">{lotLabel({ id: item.loteId, codigo: item.loteCodigo, duplicado: true })}</small>}
            </td><td>{item.cantidadNoFinita ? 'Sin verificar' : formatNumber(item.cantidad)}</td>
            <td><Badge tone={open.has(item.estado) ? 'green' : 'neutral'} state={item.estado} /></td>
            <td><ReservationActions reservation={item} saved={() => { setMessage('Reserva liberada.'); setInventoryVersion(n => n + 1); request.refresh(); }} /></td>
          </tr>} /></Panel>
      </>;
    }}</Query>
    {create && request.data && <NewReservation data={request.data} close={() => setCreate(false)} saved={() => {
      setCreate(false); setMessage('Reserva registrada.'); setInventoryVersion(n => n + 1); request.refresh();
    }} />}
  </>;
}
