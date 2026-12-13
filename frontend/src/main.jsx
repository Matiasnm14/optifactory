import { useCallback, useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import './style.css';

const names = { OPERANDO: 'Operando', DISPONIBLE: 'Disponible', DETENIDA: 'Detenida', SIN_DATOS: 'Sin datos' };
const explanations = {
  OPERANDO: 'La línea está realizando su operación.',
  DISPONIBLE: 'La línea está disponible y no está operando.',
  DETENIDA: 'Se ha observado una parada de la línea.',
  SIN_DATOS: 'Todavía no hay una observación válida de esta línea.'
};
const formatDate = value => value ? new Intl.DateTimeFormat('es-BO', { dateStyle: 'medium', timeStyle: 'medium' }).format(new Date(value)) : 'Sin registro';
async function api(path, options = {}) {
  let response;
  try {
    response = await fetch(path, { credentials: 'same-origin', cache: 'no-store', ...options,
      headers: { Accept: 'application/json', ...options.headers } });
  } catch (error) {
    if (error.name === 'AbortError') throw error;
    throw new Error('No hay conexión con el servidor. Comprueba que la aplicación esté iniciada.');
  }
  if (response.status === 401 || response.redirected) throw new Error('Tu sesión terminó. Vuelve a ingresar.');
  if (!response.ok) {
    const body = await response.json().catch(() => ({}));
    throw new Error(response.status === 403 ? 'Tu cuenta no tiene permiso para esta operación.'
      : response.status === 404 ? 'La línea no existe o ya no pertenece a tus áreas.'
      : body.detail || 'No se pudo completar la consulta. Intenta nuevamente.');
  }
  return response.json();
}
function Badge({ state }) {
  return <span className={`badge ${state}`}><span className="dot" />{names[state] || 'Sin datos'}</span>;
}
function Freshness({ line }) {
  return <div className="freshness">
    {line.vigencia === 'ULTIMO_ESTADO_CONOCIDO' && <span className="warning">Último estado conocido</span>}
    {line.comunicacion === 'NO_ACTUALIZADA' && <span className="warning">Comunicación no actualizada</span>}
    {line.vigencia === 'VIGENTE' && <span className="muted">Dato vigente</span>}
  </div>;
}
function Orders({ line }) {
  return <>{line.ordenesActivas.length ? line.ordenesActivas.map(order => <div key={order.id} className="order">
    <strong>{order.codigo || 'Orden sin código'}</strong><span>{order.estado === 'PAUSADA' ? 'Pausada' : 'En producción'}</span>
  </div>) : <span className="muted">Sin orden activa</span>}
    {line.conflictoOrdenesActivas && <span className="warning">Revisar: varias órdenes activas</span>}</>;
}
function PrevisionesReparacion({ refresh }) {
  const [page, setPage] = useState(0), [data, setData] = useState(null), [error, setError] = useState('');
  const [loading, setLoading] = useState(true), [retry, setRetry] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError('');
    api(`/api/v1/intervenciones/previsiones-reparacion?page=${page}&size=8`, { signal: controller.signal })
      .then(result => {
        if (page > 0 && page >= result.page.totalPages) { setPage(Math.max(0, result.page.totalPages - 1)); return; }
        setData(result);
      })
      .catch(e => { if (e.name !== 'AbortError') { setData(null); setError(e.message); } })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [page, refresh, retry]);
  return <section className="panel predictions" aria-labelledby="previsiones-title">
    <div className="panel-title"><div><h2 id="previsiones-title">Previsión de reparaciones</h2>
      <p>Intervenciones de todas tus áreas autorizadas. La fecha es prevista y no confirma el retorno al servicio.</p></div></div>
    {error ? <div className="empty" role="alert"><h3>No pudimos consultar las previsiones</h3><p>{error}</p>
      <button onClick={() => setRetry(n => n + 1)}>Reintentar</button></div>
      : !data && loading ? <div className="empty" role="status">Cargando previsiones…</div>
      : !data?.content?.length ? <div className="empty"><h3>No hay intervenciones para mostrar</h3></div>
      : <div className="table-wrap" aria-busy={loading}><table><thead><tr><th>Máquina</th><th>Intervención</th><th>Estado</th><th>Finalización prevista</th></tr></thead>
        <tbody>{data.content.map(item => <tr key={item.intervencionId}>
          <td><strong className="line-name">{item.maquinaNombre || 'Máquina sin nombre'}</strong><span className="muted">{item.maquinaCodigo || 'Sin código'}</span></td>
          <td><span className="muted">{item.intervencionId}</span></td><td>{item.estadoIntervencion || 'No registrado'}</td>
          <td>{item.situacion === 'PREVISTA' ? <><strong>Prevista</strong><time className="muted" dateTime={item.finalizacionPrevista}>{formatDate(item.finalizacionPrevista)}</time></>
            : item.situacion === 'DATOS_INCOMPLETOS' ? 'Estimación histórica incompleta' : 'Sin estimación'}</td>
        </tr>)}</tbody></table></div>}
    <footer className="panel-footer"><span>Las fechas se muestran en tu zona horaria.</span><div className="pagination">
      <button disabled={loading || page === 0} onClick={() => setPage(p => p - 1)}>Anterior</button>
      <span>Página {page + 1} de {Math.max(1, data?.page.totalPages || 1)}</span>
      <button disabled={loading || !data || page + 1 >= data.page.totalPages} onClick={() => setPage(p => p + 1)}>Siguiente</button>
    </div></footer>
  </section>;
}
function DisponibilidadRetorno({ refresh }) {
  const [page, setPage] = useState(0), [data, setData] = useState(null), [error, setError] = useState('');
  const [loading, setLoading] = useState(true), [retry, setRetry] = useState(0);
  const [selectedMachine, setSelectedMachine] = useState(null), [historyPage, setHistoryPage] = useState(0);
  const [history, setHistory] = useState(null), [historyError, setHistoryError] = useState('');
  const [historyLoading, setHistoryLoading] = useState(false);
  const motivos = { MAQUINA_INACTIVA: 'Máquina inactiva', ESTADO_MAQUINA_DESCONOCIDO: 'Estado de máquina desconocido',
    SUSPENSION_SEGURIDAD: 'Suspensión o cambio de seguridad', PARADA: 'Parada o cambio posterior',
    INTERVENCION: 'Intervención pendiente, posterior o sin revisar', EVALUACION_PENDIENTE: 'Evaluación pendiente o rechazada',
    EVALUACION_REGISTRADA: 'Evaluación pendiente', RETORNO_RECHAZADO: 'Retorno rechazado',
    RETORNO_APROBADO: 'Retorno autorizado', SIN_REGISTRO: 'Sin registro de retorno' };
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError('');
    api(`/api/v1/maquinas/disponibilidad-retorno?page=${page}&size=8`, { signal: controller.signal })
      .then(result => {
        if (page > 0 && page >= result.page.totalPages) { setPage(Math.max(0, result.page.totalPages - 1)); return; }
        setData(result);
      }).catch(e => { if (e.name !== 'AbortError') { setData(null); setError(e.message); } })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [page, refresh, retry]);
  useEffect(() => {
    if (!selectedMachine) { setHistory(null); setHistoryError(''); return; }
    const controller = new AbortController();
    setHistory(null); setHistoryLoading(true); setHistoryError('');
    api(`/api/v1/maquinas/${encodeURIComponent(selectedMachine.maquinaId)}/disponibilidad-retorno/historial?page=${historyPage}&size=8`, { signal: controller.signal })
      .then(setHistory).catch(e => { if (e.name !== 'AbortError') setHistoryError(e.message); })
      .finally(() => { if (!controller.signal.aborted) setHistoryLoading(false); });
    return () => controller.abort();
  }, [selectedMachine, historyPage, refresh]);
  return <section className="panel predictions" aria-labelledby="disponibilidad-title">
    <div className="panel-title"><div><h2 id="disponibilidad-title">Disponibilidad de retorno por máquina</h2>
      <p>Todas tus áreas autorizadas. El retorno se consulta por separado del estado operativo de la línea.</p></div></div>
    {error ? <div className="empty" role="alert"><h3>No pudimos consultar la disponibilidad</h3><p>{error}</p>
      <button onClick={() => setRetry(n => n + 1)}>Reintentar</button></div>
      : !data && loading ? <div className="empty" role="status">Cargando disponibilidad…</div>
      : !data?.content?.length ? <div className="empty"><h3>No hay máquinas para mostrar</h3></div>
      : <div className="table-wrap" aria-busy={loading}><table><thead><tr><th>Máquina</th><th>Disponibilidad de retorno</th><th>Detalle</th><th>Último registro</th><th>Historial</th></tr></thead>
        <tbody>{data.content.map(item => <tr key={item.maquinaId}>
          <td><strong className="line-name">{item.nombre || 'Máquina sin nombre'}</strong><span className="muted">{item.codigo || 'Sin código'}</span></td>
          <td><strong>{item.estado === 'DISPONIBLE' ? 'Disponible' : item.estado === 'NO_DISPONIBLE' ? 'No disponible' : 'Sin registro'}</strong></td>
          <td>{motivos[item.motivo] || 'Sin registro'}</td><td><time dateTime={item.ultimoRegistroEn || undefined}>{formatDate(item.ultimoRegistroEn)}</time></td>
          <td><button type="button" onClick={() => { setHistoryPage(0); setSelectedMachine(item); }} aria-label={`Ver historial de ${item.nombre || item.codigo || 'la máquina'}`}>Ver historial</button></td>
        </tr>)}</tbody></table></div>}
    {selectedMachine && <section className="availability-history" aria-labelledby="historial-disponibilidad-title">
      <div className="panel-title"><div><h3 id="historial-disponibilidad-title">Historial de {selectedMachine.nombre || selectedMachine.codigo || 'máquina'}</h3>
        <p>Eventos de evaluación y decisión visibles para tus áreas.</p></div><button onClick={() => setSelectedMachine(null)}>Cerrar historial</button></div>
      {historyError ? <p role="alert" className="error">No se pudo consultar el historial: {historyError}</p>
        : historyLoading ? <p role="status" className="empty">Cargando historial…</p>
        : !history?.content?.length ? <p className="empty">No hay eventos visibles.</p>
        : <div className="table-wrap"><table><thead><tr><th>Evento</th><th>Estado registrado</th><th>Responsable</th><th>Fecha</th></tr></thead>
          <tbody>{history.content.map(item => <tr key={item.id}><td>{motivos[item.evento] || item.evento}</td>
            <td>{item.estado === 'DISPONIBLE' ? 'Disponible' : 'No disponible'}
              {item.motivo !== item.evento && motivos[item.motivo] && <span className="muted">{motivos[item.motivo]}</span>}</td><td>{item.responsableId}</td>
            <td><time dateTime={item.ocurridoEn}>{formatDate(item.ocurridoEn)}</time></td></tr>)}</tbody></table></div>}
      <div className="panel-footer pagination"><button disabled={historyLoading || historyPage === 0} onClick={() => setHistoryPage(p => p - 1)}>Anterior</button>
        <span>Página {historyPage + 1} de {Math.max(1, history?.page.totalPages || 1)}</span>
        <button disabled={historyLoading || !history || historyPage + 1 >= history.page.totalPages} onClick={() => setHistoryPage(p => p + 1)}>Siguiente</button></div>
    </section>}
    <footer className="panel-footer"><span>El último registro no sustituye la revisión de seguridad.</span><div className="pagination">
      <button disabled={loading || page === 0} onClick={() => setPage(p => p - 1)}>Anterior</button>
      <span>Página {page + 1} de {Math.max(1, data?.page.totalPages || 1)}</span>
      <button disabled={loading || !data || page + 1 >= data.page.totalPages} onClick={() => setPage(p => p + 1)}>Siguiente</button>
    </div></footer>
  </section>;
}
function App() {
  const [areas, setAreas] = useState([]), [area, setArea] = useState('');
  const [page, setPage] = useState(0), [sort, setSort] = useState('nombre,asc');
  const [data, setData] = useState(null), [error, setError] = useState('');
  const [loading, setLoading] = useState(true), [updated, setUpdated] = useState(null);
  const [refresh, setRefresh] = useState(0), [auto, setAuto] = useState(true);
  const [areaError, setAreaError] = useState('');
  const [selected, setSelected] = useState(() => location.hash.startsWith('#linea/') ? location.hash.slice(7) : '');
  const [detail, setDetail] = useState(null), [detailError, setDetailError] = useState('');
  const [newState, setNewState] = useState(''), [saving, setSaving] = useState(false), [saved, setSaved] = useState('');
  const [detailRefresh, setDetailRefresh] = useState(0);
  const dialog = useRef(null);
  const reload = useCallback(() => { setRefresh(n => n + 1); setDetailRefresh(n => n + 1); }, []);

  useEffect(() => {
    const change = () => setSelected(location.hash.startsWith('#linea/') ? location.hash.slice(7) : '');
    addEventListener('hashchange', change);
    return () => removeEventListener('hashchange', change);
  }, []);
  useEffect(() => {
    const controller = new AbortController();
    (async () => {
      try {
        let result = [], index = 0, response;
        do {
          response = await api(`/api/v1/areas?size=100&page=${index++}&sort=nombre,asc`, { signal: controller.signal });
          result.push(...response.content);
        } while (index < response.page.totalPages);
        setAreas(result); setAreaError('');
      } catch (e) { if (e.name !== 'AbortError') setAreaError(e.message); }
    })();
    return () => controller.abort();
  }, [refresh]);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError('');
    const params = new URLSearchParams({ page, size: 8, sort });
    if (area) params.set('areaId', area);
    api(`/api/v1/lineas/estados?${params}`, { signal: controller.signal }).then(result => {
      if (page > 0 && page >= result.page.totalPages) { setPage(Math.max(0, result.page.totalPages - 1)); return; }
      setData(result); setUpdated(new Date());
    }).catch(e => { if (e.name !== 'AbortError') { setError(e.message); setData(null); } })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [area, page, sort, refresh]);
  useEffect(() => {
    if (!auto) return;
    const timer = setInterval(() => { if (!document.hidden) reload(); }, 30000);
    return () => clearInterval(timer);
  }, [auto, reload]);
  useEffect(() => {
    if (!selected) { dialog.current?.close(); setDetail(null); return; }
    if (!dialog.current.open) dialog.current.showModal();
    setSaved(''); setNewState(''); setDetail(null); setDetailError('');
    const controller = new AbortController();
    api(`/api/v1/lineas/${encodeURIComponent(selected)}/estado`, { signal: controller.signal })
      .then(setDetail).catch(e => { if (e.name !== 'AbortError') setDetailError(e.message); });
    return () => controller.abort();
  }, [selected]);
  useEffect(() => {
    if (!selected || !detailRefresh || saving) return;
    const controller = new AbortController();
    api(`/api/v1/lineas/${encodeURIComponent(selected)}/estado`, { signal: controller.signal })
      .then(result => { setDetail(result); setDetailError(''); })
      .catch(e => { if (e.name !== 'AbortError') { setDetail(null); setDetailError(e.message); } });
    return () => controller.abort();
  }, [detailRefresh, selected, saving]);

  async function save(event) {
    event.preventDefault(); setSaving(true); setSaved(''); setDetailError('');
    try {
      const token = await api('/api/v1/csrf');
      await api(`/api/v1/lineas/${encodeURIComponent(selected)}/estado`, { method: 'POST',
        headers: { 'Content-Type': 'application/json', [token.headerName]: token.token },
        body: JSON.stringify({ estado: newState }) });
      const current = await api(`/api/v1/lineas/${encodeURIComponent(selected)}/estado`);
      setDetail(current); setNewState(''); setSaved('Observación guardada. El historial anterior se conserva.');
      setRefresh(n => n + 1);
    } catch (e) { setDetailError(e.message); }
    finally { setSaving(false); }
  }
  async function logout() {
    try {
      const token = await api('/api/v1/csrf');
      await fetch('/logout', { method: 'POST', headers: { [token.headerName]: token.token } });
      location.href = '/login?logout';
    } catch { location.href = '/login'; }
  }
  const lines = data?.content || [];
  return <div className="shell">
    <aside className="sidebar"><a className="brand" href="/monitoreo/"><span className="brand-icon">O</span>optifactory<span className="brand-dot">.</span></a>
      <div className="workspace">PLANTA INDUSTRIAL</div><nav aria-label="Principal"><a className="nav-active" href="/monitoreo/"><span aria-hidden="true">▦</span> Monitoreo de líneas</a><a href="/alertas/">Alertas</a><a href="/alternativas-operativas/index.html">Comparar alternativas</a></nav>
      <div className="sidebar-bottom"><span className="avatar">SP</span><div><strong>Supervisión</strong><small>Acceso por área</small></div><button className="signout" onClick={logout}>Salir</button></div>
    </aside>
    <main>
      <header className="topbar"><span>Operaciones <span className="slash">/</span> <strong>Monitoreo</strong></span><span className="live-label">{auto ? 'Consulta cada 30 s' : 'Actualización manual'}</span></header>
      <div className="content">
        <div className="heading"><div><p className="eyebrow">VISIBILIDAD DE LA OPERACIÓN</p><h1>Estado de las líneas</h1><p className="subtitle">Consulta la actividad, las órdenes y la vigencia de cada línea.</p></div>
          <button className="primary" onClick={reload} disabled={loading}>{loading ? 'Consultando…' : 'Actualizar datos'}</button></div>
        <section className="summary" aria-label="Resumen de la consulta">
          <article><span>Líneas en la consulta</span><strong>{data?.page.totalElements ?? '—'}</strong><small>En tus áreas autorizadas</small></article>
          {['OPERANDO', 'DISPONIBLE', 'DETENIDA'].map(state => <article key={state}><span><i className={`dot ${state}`} />{names[state]}</span><strong>{data ? lines.filter(l => l.estado === state).length : '—'}</strong><small>En esta página · último estado</small></article>)}
        </section>
        <section className="panel" aria-labelledby="lines-title">
          <div className="panel-title"><div><h2 id="lines-title">Líneas de producción</h2><p>El estado operativo y la comunicación se muestran por separado.</p></div><span className="count">{data?.page.totalElements ?? '—'} líneas</span></div>
          <div className="filters"><label>Área<select value={area} onChange={e => {setArea(e.target.value); setPage(0);}}><option value="">Todas mis áreas</option>{areas.map(a => <option key={a.id} value={a.id}>{a.nombre || 'Área sin nombre'}</option>)}</select></label>
            <label>Ordenar por<select value={sort} onChange={e => {setSort(e.target.value);setPage(0);}}><option value="nombre,asc">Nombre: A a Z</option><option value="nombre,desc">Nombre: Z a A</option></select></label>
            <label className="auto"><input type="checkbox" checked={auto} onChange={e => setAuto(e.target.checked)} /> Actualización automática</label></div>
          {areaError && <div role="alert" className="error">No se pudieron cargar las áreas: {areaError}</div>}
          {error ? <div className="empty" role="alert"><h3>No pudimos consultar las líneas</h3><p>{error}</p><button onClick={reload}>Reintentar</button> <a href="/login">Ingresar de nuevo</a></div>
            : !data && loading ? <div className="empty" role="status">Cargando líneas…</div>
            : !lines.length ? <div className="empty"><span className="empty-icon">▦</span><h3>No hay líneas para mostrar</h3><p>Selecciona otra área o consulta con el responsable de la planta.</p>{area && <button onClick={() => {setArea('');setPage(0);}}>Ver todas mis áreas</button>}</div>
            : <div className="table-wrap" aria-busy={loading}><table><thead><tr><th>Línea / área</th><th>Estado operativo</th><th>Orden activa</th><th>Fuente / actualización</th><th><span className="sr-only">Detalle</span></th></tr></thead>
              <tbody>{lines.map(line => <tr key={line.id}><td><strong className="line-name">{line.nombre || 'Línea sin nombre'}</strong><span className="muted">{areas.find(a => a.id === line.areaId)?.nombre || 'Área asignada'}{line.activo === false ? ' · Inactiva' : ''}</span></td>
                <td><Badge state={line.estado} /><Freshness line={line} /></td><td><Orders line={line} /></td>
                <td><span>{line.tipoFuente === 'MANUAL' ? 'Registro manual' : line.fuenteNombre || 'Sin fuente'}</span><time className="muted" dateTime={line.ultimaActualizacion}>{formatDate(line.ultimaActualizacion)}</time></td>
                <td><a className="detail-link" href={`#linea/${line.id}`} aria-label={`Ver detalle de ${line.nombre}`}>Ver detalle</a></td></tr>)}</tbody></table></div>}
          <footer className="panel-footer"><span role="status">{updated ? `Última consulta: ${formatDate(updated)}` : 'Esperando datos'}{loading && data ? ' · Actualizando…' : ''}</span>
            <div className="pagination"><button disabled={loading || page === 0} onClick={() => setPage(p => p - 1)}>Anterior</button><span>Página {page + 1} de {Math.max(1, data?.page.totalPages || 1)}</span><button disabled={loading || !data || page + 1 >= data.page.totalPages} onClick={() => setPage(p => p + 1)}>Siguiente</button></div></footer>
        </section>
        <PrevisionesReparacion refresh={refresh} />
        <DisponibilidadRetorno refresh={refresh} />
        <div className="note"><span aria-hidden="true">ⓘ</span><p><strong>Un dato vencido conserva su último estado conocido.</strong> La falta de comunicación no significa que una línea esté detenida. Las fechas se muestran en tu zona horaria.</p></div>
      </div>
    </main>
    <dialog ref={dialog} onCancel={e => { if(saving) e.preventDefault(); else location.hash = ''; }} onClose={() => { location.hash = ''; }} aria-labelledby="detail-title">
      <div className="modal-head"><div><p className="eyebrow">DETALLE DE LÍNEA</p><h2 id="detail-title">{detail?.nombre || 'Consultar línea'}</h2></div><button aria-label="Cerrar detalle" disabled={saving} onClick={() => {location.hash = '';}}>✕</button></div>
      {detailError && <div role="alert" className="error">{detailError} <button onClick={() => setDetailRefresh(n => n + 1)}>Reintentar</button></div>}
      {!detail && !detailError && <p role="status">Cargando detalle…</p>}
      {detail && <><div className="detail-state"><Badge state={detail.estado} /><p>{explanations[detail.estado]}</p><Freshness line={detail} /></div>
        <dl className="detail-grid"><div><dt>Área</dt><dd>{areas.find(a => a.id === detail.areaId)?.nombre || 'Área asignada'}</dd></div><div><dt>Fuente</dt><dd>{detail.tipoFuente === 'MANUAL' ? 'Registro manual' : detail.fuenteNombre || 'Sin fuente'}</dd></div>
          <div><dt>Última observación</dt><dd>{formatDate(detail.ultimaActualizacion)}</dd></div><div><dt>Recibida en el sistema</dt><dd>{formatDate(detail.recibidoEn)}</dd></div>
          <div><dt>Última comunicación válida</dt><dd>{detail.tipoFuente === 'MANUAL' ? 'No aplica al registro manual' : formatDate(detail.ultimaComunicacionValida)}</dd></div><div><dt>Órdenes activas</dt><dd><Orders line={detail} /></dd></div></dl>
        <form className="record-form" onSubmit={save}><h3>Registrar una observación</h3><p>Selecciona el estado que observas ahora. Se guardará con tu usuario y la hora actual.</p>
          <label>Estado observado<select required disabled={saving || !detail.activo} value={newState} onChange={e => setNewState(e.target.value)}><option value="">Seleccionar estado</option>{Object.entries(names).filter(([v]) => v !== 'SIN_DATOS').map(([v,label]) => <option key={v} value={v}>{label}</option>)}</select></label>
          {newState && <p>{explanations[newState]}</p>}
          {!detail.activo && <p className="warning">Esta línea está inactiva. Solo se permite consultar sus datos.</p>}
          <button className="primary" disabled={saving || !newState || !detail.activo}>{saving ? 'Guardando…' : 'Guardar observación'}</button>
          {saved && <p role="status" className="success">{saved}</p>}</form></>}
    </dialog>
  </div>;
}
createRoot(document.getElementById('root')).render(<App />);
