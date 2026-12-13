import { useCallback, useEffect, useState } from 'react';
import { api, post, resources, useRequest, withOrderProgress } from './api.js';
import { activeOrder, byId, formatNumber, formatPercent, fullDate, orderMetrics, showDate, totalsByUnit } from './metrics.js';
import { Badge, Dialog, Empty, Heading, Icon, Notice, Panel, Progress, Query, Select, Stats } from './ui.jsx';

export const productionResources = ['ordenes-produccion', 'versiones-producto', 'productos',
  'operaciones-orden', 'registros-produccion', 'correcciones-produccion'];
const states = [['OPERANDO', 'Operando'], ['DISPONIBLE', 'Disponible'], ['DETENIDA', 'Detenida']];
const loadSummary = async signal => ({
  ...await withOrderProgress(await resources(['lineas/estados'],
    ['areas', 'paradas', 'evaluaciones-interrupcion', ...productionResources], signal),
    signal, order => activeOrder.has(order.estado)),
  updated: new Date(),
});

function LineSource({ line }) {
  return line.tipoFuente === 'MANUAL' ? 'Registro manual' : line.fuenteNombre || 'Sin fuente';
}

function Freshness({ line }) {
  return <div className="freshness">
    {line.activo === false && <small>Inactiva</small>}
    {line.vigencia === 'ULTIMO_ESTADO_CONOCIDO' && <small>Último estado conocido</small>}
    {line.comunicacion === 'NO_ACTUALIZADA' && <small>Comunicación no actualizada</small>}
    {line.vigencia === 'VIGENTE' && <small className="muted">Dato vigente</small>}
  </div>;
}

function LineDetail({ id, close, areas, onSaved, refreshToken }) {
  const load = useCallback(signal => api(`/api/v1/lineas/${encodeURIComponent(id)}/estado`, { signal }), [id]);
  const request = useRequest(load);
  const [state, setState] = useState('');
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState('');
  const [error, setError] = useState(null);
  const { refresh } = request;

  useEffect(() => {
    if (refreshToken) refresh();
  }, [refresh, refreshToken]);

  async function save(event) {
    event.preventDefault();
    setSaving(true);
    setError(null);
    setMessage('');
    try {
      await post(`lineas/${encodeURIComponent(id)}/estado`, { estado: state });
      setState('');
      setMessage('Observación guardada.');
      onSaved();
    } catch (problem) {
      setError(problem);
    } finally {
      setSaving(false);
    }
  }

  return <Dialog title={request.data?.nombre || 'Detalle de línea'} close={close} busy={saving}>
    <Query request={request}>{line => <>
      <Badge state={line.estado} /><Freshness line={line} />
      <dl className="facts">
        <div><dt>Área</dt><dd>{areas.get(line.areaId)?.nombre || 'Área asignada'}</dd></div>
        <div><dt>Fuente</dt><dd><LineSource line={line} /></dd></div>
        <div><dt>Última observación</dt><dd>{showDate(line.ultimaActualizacion)}</dd></div>
        <div><dt>Recibida en el sistema</dt><dd>{showDate(line.recibidoEn)}</dd></div>
        <div><dt>Última comunicación válida</dt><dd>{line.tipoFuente === 'MANUAL' ? 'No aplica al registro manual' : showDate(line.ultimaComunicacionValida)}</dd></div>
        <div><dt>Órdenes activas</dt><dd>{line.ordenesActivas.length ? line.ordenesActivas.map(item =>
          <span className="order-label" key={item.id}>{item.codigo || 'Orden sin código'} <Badge state={item.estado} /></span>) : 'Sin orden activa'}
          {line.conflictoOrdenesActivas && <small className="warning-text">Revisar: varias órdenes activas</small>}</dd></div>
      </dl>
      {message && <p role="status" className="success">{message}</p>}
      {error && <Notice error={error} />}
      {line.activo ? <form className="record-form" onSubmit={save}>
        <h3>Registrar una observación</h3>
        <Select label="Estado observado" options={states} value={state} onChange={e => setState(e.target.value)} required disabled={saving} />
        <button className="primary" disabled={saving || !state}>{saving ? 'Guardando…' : 'Guardar observación'}</button>
      </form> : <p className="muted">Esta línea inactiva permite consultar el historial registrado.</p>}
    </>}</Query>
  </Dialog>;
}

function LineRow({ line, area, orders }) {
  return <article className="line-row">
    <div className="line-identity">
      <a href={`#linea/${line.id}`}>{line.nombre || 'Línea sin nombre'}</a>
      <small>{area?.nombre || 'Área asignada'}</small>
      <small><LineSource line={line} /></small>
    </div>
    <div className="line-activity">
      <div className="line-row-head"><div>
        {line.ordenesActivas.length ? line.ordenesActivas.map(order => <div key={order.id}>
          <a href={`#produccion/${order.id}`}>{order.codigo || 'Orden sin código'}</a>
          {orders.get(order.id)?.product?.nombre && <span className="muted"> · {orders.get(order.id).product.nombre}</span>}
        </div>) : <span className="muted">Sin orden activa</span>}
      </div><Badge state={line.estado} /></div>
      {line.ordenesActivas.map(order => {
        const value = orders.get(order.id)?.progress;
        return <div className="line-progress" key={order.id}>
          <Progress value={value} label={order.codigo || 'Avance de la orden'} segments tone={order.estado === 'PAUSADA' ? 'amber' : ''} />
          {value != null && <strong>{formatPercent(value)}</strong>}
        </div>;
      })}
      <Freshness line={line} />
      {line.conflictoOrdenesActivas && <small className="warning-text">Varias órdenes activas</small>}
    </div>
    <a className="line-detail" href={`#linea/${line.id}`} aria-label={`Ver detalle de ${line.nombre}`}><Icon name="arrow" /></a>
  </article>;
}

export function Summary({ id, navigate }) {
  const request = useRequest(loadSummary);
  const { refresh } = request;
  const [area, setArea] = useState('');
  const [sort, setSort] = useState('asc');
  const [rawPage, setPage] = useState(0);
  const [auto, setAuto] = useState(true);
  const [detailRefresh, setDetailRefresh] = useState(0);
  const reload = useCallback(() => { refresh(); setDetailRefresh(n => n + 1); }, [refresh]);

  useEffect(() => {
    if (!auto) return;
    const timer = setInterval(() => { if (!document.hidden) reload(); }, 30000);
    return () => clearInterval(timer);
  }, [auto, reload]);

  const areas = byId(request.data?.areas);
  return <>
    <Heading title="La fábrica, de un vistazo" description={fullDate.format(new Date())}
      action={<button onClick={reload} disabled={request.pending}><Icon name="refresh" />Actualizar datos</button>} />
    <Query request={request}>{data => {
      const lines = data['lineas/estados'].filter(line => !area || line.areaId === area).sort((a, b) =>
        (sort === 'asc' ? 1 : -1) * (a.nombre ?? '').localeCompare(b.nombre ?? '', 'es', { numeric: true }));
      const lineIds = new Set(lines.map(line => line.id));
      const active = lines.filter(line => line.activo);
      const orders = orderMetrics(data);
      const activeOrders = new Set(lines.flatMap(line => line.ordenesActivas.map(order => order.id)));
      const scopedOrders = orders.filter(order => activeOrders.has(order.id) && activeOrder.has(order.estado));
      const totals = totalsByUnit(scopedOrders);
      const interruptions = data.paradas?.filter(stop => !stop.fin &&
        (!area || lineIds.has(stop.lineaId) || scopedOrders.some(order => order.id === stop.ordenId)))
        .sort((a, b) => Date.parse(b.inicio) - Date.parse(a.inicio));
      const firstStop = interruptions?.[0];
      const evaluation = firstStop && data['evaluaciones-interrupcion']?.find(item => item.paradaId === firstStop.id);
      const orderLookup = byId(orders);
      const stale = lines.filter(line => line.comunicacion === 'NO_ACTUALIZADA');
      const totalPages = Math.max(1, Math.ceil(lines.length / 8));
      const page = Math.min(rawPage, totalPages - 1);
      return <>
        {firstStop && <Notice><strong>{firstStop.descripcion || 'Parada abierta'}</strong>
          {firstStop.inicio && <span> · {showDate(firstStop.inicio)}</span>}
          {' '}<a href={evaluation ? `#escenarios/${evaluation.id}` : '#escenarios'}>Consultar escenarios <Icon name="arrow" size={14} /></a></Notice>}
        <Stats entries={[
          { label: 'Líneas operando', value: formatNumber(active.filter(line => line.estado === 'OPERANDO').length),
            note: `De ${formatNumber(active.length)} líneas activas · último estado` },
          { label: 'Órdenes en curso', value: formatNumber(activeOrders.size), note: 'En producción o en pausa' },
          { label: 'Líneas detenidas', value: formatNumber(active.filter(line => line.estado === 'DETENIDA').length), note: 'Último estado registrado', tone: 'red-text' },
          { label: 'Avance en curso', value: totals.length === 1 ? formatPercent(totals[0].progress) : '—',
            note: totals.length > 1 ? 'Consultar avance por unidad' : totals[0]?.progress != null
              ? (totals[0].complete ? 'Producción aceptada sobre la meta' : 'Solo órdenes con avance medido') : 'Sin cantidades comparables' },
        ]} />
        <div className="dashboard-grid">
          <Panel title="Líneas de producción" meta={`${formatNumber(lines.length)} líneas`}>
            <div className="filter-bar">
              <Select label="Área" options={[...areas.values()].map(item => [item.id, item.nombre || 'Área sin nombre'])}
                placeholder="Todas mis áreas" value={area} onChange={event => { setArea(event.target.value); setPage(0); }} />
              <label>Ordenar por<select value={sort} onChange={event => { setSort(event.target.value); setPage(0); }}>
                <option value="asc">Nombre · A–Z</option><option value="desc">Nombre · Z–A</option></select></label>
              <label className="check"><input type="checkbox" checked={auto} onChange={event => setAuto(event.target.checked)} /> Cada 30 s</label>
            </div>
            {lines.length ? lines.slice(page * 8, page * 8 + 8).map(line =>
              <LineRow key={line.id} line={line} area={areas.get(line.areaId)} orders={orderLookup} />)
              : <div className="empty">No hay líneas para mostrar.{area && <p><button onClick={() => { setArea(''); setPage(0); }}>Ver todas mis áreas</button></p>}</div>}
            <footer className="panel-footer list-footer">
              <span role="status">{request.pending ? 'Actualizando…' : `Consulta ${showDate(data.updated)}`}</span>
              <div className="pagination"><button disabled={page === 0 || request.pending} onClick={() => setPage(page - 1)}>Anterior</button>
                <span>{page + 1} / {totalPages}</span>
                <button disabled={page + 1 === totalPages || request.pending} onClick={() => setPage(page + 1)}>Siguiente</button></div>
            </footer>
          </Panel>
          <Panel title="Avisos operativos" meta={formatNumber((interruptions?.length ?? 0) + stale.length)}>
            {!interruptions?.length && !stale.length && <Empty>Sin avisos en esta consulta.</Empty>}
            {interruptions?.map(stop => <div className="alert-item" key={stop.id}>
              <Badge tone="red">Parada abierta</Badge>
              <strong>{stop.descripcion || 'Parada registrada'}</strong>
              <small>{lines.find(line => line.id === stop.lineaId)?.nombre || showDate(stop.inicio)}</small>
            </div>)}
            {stale.map(line => <div className="alert-item" key={line.id}>
              <Badge tone="amber">Comunicación</Badge>
              <a href={`#linea/${line.id}`}>{line.nombre}</a>
              <small>Se muestra la última observación registrada.</small>
            </div>)}
            {interruptions == null && <Empty>Tu cuenta no tiene acceso al registro de paradas.</Empty>}
            <div className="alert-item"><a href="/alertas/">Abrir bandeja de alertas</a></div>
          </Panel>
        </div>
      </>;
    }}</Query>
    {id && <LineDetail key={id} id={id} close={() => navigate('resumen')} areas={areas}
      onSaved={reload} refreshToken={detailRefresh} />}
  </>;
}
