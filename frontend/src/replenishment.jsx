import { useState } from 'react';
import { post, resources, useRequest } from './api.js';
import { byId } from './metrics.js';
import { Badge, FormDialog, Panel, Query, Select, Table } from './ui.jsx';

const resource = 'solicitudes-reposicion';
const load = signal => resources([resource, 'areas'], [], signal);
const date = value => value ? new Date(value).toLocaleString('es-BO') : '—';

function NewRequest({ articles, orders, canListOrders, areas, close, saved }) {
  const [order, setOrder] = useState('');
  const [article, setArticle] = useState('');
  const active = areas.filter(item => item.activo);
  return <FormDialog title="Solicitar reposición" close={close} onSaved={saved} submitLabel="Enviar solicitud"
    onSave={form => post(resource, {
      articuloId: article, cantidad: Number(form.get('quantity')), motivo: form.get('reason'),
      ordenId: order.trim() || null, areaId: form.get('area') || null,
    })}>
    <Select label="Artículo" required value={article} onChange={event => setArticle(event.target.value)}
      options={[...articles.values()].filter(item => item.activo).map(item => [item.id, item.nombre || item.codigo || item.id])} />
    <label>Cantidad ({articles.get(article)?.unidad || 'unidad del artículo'})
      <input name="quantity" type="number" min="0" step="any" required
        onInput={event => event.target.setCustomValidity(event.target.valueAsNumber <= 0 ? 'Ingresa una cantidad positiva.' : '')} /></label>
    <label>Motivo<input name="reason" required pattern=".*\S.*" /></label>
    {canListOrders ? <Select label="Orden afectada" placeholder="Sin orden" value={order}
      onChange={event => setOrder(event.target.value)} options={[...orders.values()].map(item => [item.id, item.codigo || item.id])} />
      : <label>ID de la orden (opcional)<input value={order} onChange={event => setOrder(event.target.value)} /></label>}
    {!order.trim() && <Select name="area" label="Área" required defaultValue={active.length === 1 ? active[0].id : ''}
      options={active.map(item => [item.id, item.nombre || item.id])} />}
  </FormDialog>;
}

function Decision({ item, article, close, saved }) {
  const [decision, setDecision] = useState('');
  return <FormDialog title="Resolver solicitud" close={close} onSaved={saved} submitLabel="Registrar decisión"
    onSave={form => post(resource + '/' + item.id + '/decision', {
      decision, justificacion: form.get('reason').trim() || null,
    })}>
    <p><strong>{article?.nombre || item.articuloId}</strong> · {item.cantidad} {article?.unidad}</p>
    <p>{item.motivo}</p>
    <small className="code block">{item.id}</small>
    <Select label="Decisión" required value={decision} onChange={event => setDecision(event.target.value)}
      options={[['APROBAR', 'Aprobar'], ['RECHAZAR', 'Rechazar']]} />
    <label>Justificación {decision === 'RECHAZAR' ? '(obligatoria)' : '(opcional)'}
      <input name="reason" required={decision === 'RECHAZAR'} pattern=".*\S.*" /></label>
  </FormDialog>;
}

export function Replenishment({ articles, orders, canListOrders }) {
  const request = useRequest(load);
  const [create, setCreate] = useState(false);
  const [selected, setSelected] = useState(null);
  const [message, setMessage] = useState('');
  function saved() {
    setCreate(false);
    setSelected(null);
    setMessage(selected ? 'Decisión registrada.' : 'Solicitud registrada.');
    request.refresh();
  }
  return <Panel title="Solicitudes de reposición" meta={request.data &&
    <button className="primary" onClick={() => { setMessage(''); setCreate(true); }}>Solicitar reposición</button>}>
    {message && <p role="status" className="success">{message}</p>}
    <Query request={request}>{data => {
      const areas = byId(data.areas);
      return <>
        <Table caption="Seguimiento de reposiciones" headers={['Solicitud', 'Artículo', 'Área y orden', 'Motivo', 'Estado', 'Decisión']}
          rows={[...data[resource]].sort((a, b) => (b.creadaEn || '').localeCompare(a.creadaEn || ''))} empty="No hay solicitudes de reposición." row={item => <tr key={item.id}>
            <td>{date(item.creadaEn)}<small className="code block">{item.id}</small>
              <small className="block">Solicitante {item.solicitanteId || 'sin registrar'}</small></td>
            <td>{articles.get(item.articuloId)?.nombre || item.articuloId}
              <small className="block">{item.cantidadNoFinita
                ? 'Cantidad original (' + item.cantidadNoFinita + ')'
                : <>{item.cantidad ?? '—'} {articles.get(item.articuloId)?.unidad}</>}</small></td>
            <td>{areas.get(item.areaId)?.nombre || item.areaId}
              <small className="block">{orders.get(item.ordenId)?.codigo || item.ordenId || 'Sin orden'}</small></td>
            <td>{item.motivo}</td>
            <td>{item.estado === 'PENDIENTE_CONCILIACION'
              ? <Badge tone="amber">Pendiente de conciliación</Badge>
              : <Badge state={item.estado} />}</td>
            <td>{item.estado === 'PENDIENTE_CONCILIACION'
              ? item.mensajeConciliacion
              : item.estado === 'PENDIENTE' && !item.decision
              ? <button className="secondary" disabled={request.pending}
                onClick={() => { setMessage(''); setSelected(item); }}>Resolver</button>
              : <>{item.decision || '—'}<small className="block">{item.justificacion}</small>
                <small className="block">{date(item.decididoEn)} · {item.decididoPor}</small></>}</td>
          </tr>} />
        {selected && <Decision item={selected} article={articles.get(selected.articuloId)}
          close={() => { setSelected(null); request.refresh(); }} saved={saved} />}
        {create && <NewRequest articles={articles} orders={orders} canListOrders={canListOrders}
          areas={data.areas} close={() => setCreate(false)} saved={saved} />}
      </>;
    }}</Query>
  </Panel>;
}
