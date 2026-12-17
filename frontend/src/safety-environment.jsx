import { useCallback, useEffect, useRef, useState } from 'react';
import { api, collection, post, put, useRequest } from './api.js';
import { showDate } from './metrics.js';
import { FormDialog, Heading, Notice, Panel, Query, Select, Table } from './ui.jsx';
import { readExact } from './order-corrections.jsx';

const opts = rows => (rows || []).map(x => [x.id, [x.codigo, x.nombre].filter(Boolean).join(' · ') || x.id]);
const iso = value => { const date = new Date(value); if (!value || !Number.isFinite(+date)) throw Object.assign(new Error('Revisá la fecha y hora.'), { status: 400 }); return date.toISOString(); };
const local = value => { if (!value) return ''; const d = new Date(value); return new Date(+d - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16); };
const show = v => v == null ? 'Sin dato' : String(v);
export const canResume = (events, event) => event.tipo === 'ACTIVIDAD_SUSPENDIDA' &&
  !events.some(other => other.tipo === 'REANUDACION_AUTORIZADA' && other.registroId === event.registroId);

export function PageNavigation({ page, totalPages, pending, setPage }) {
  const total = Math.max(1, Number(totalPages) || 0);
  return <nav aria-label="Paginación"><button disabled={page === 0 || pending} onClick={() => setPage(page - 1)}>Anterior</button>
    <span> Página {page + 1} de {total} </span><button disabled={pending || page + 1 >= total} onClick={() => setPage(page + 1)}>Siguiente</button></nav>;
}
function usePaged(path, filters = {}) {
  const [page, setPage] = useState(0);
  const query = new URLSearchParams({ ...filters, page, size: 20 }).toString();
  const load = useCallback(signal => api(`/api/v1/${path}?${query}`, { signal }, readExact), [path, query]);
  const request = useRequest(load);
  const paging = data => <PageNavigation page={page} totalPages={data.page?.totalPages} pending={request.pending} setPage={setPage} />;
  return { request, paging, reset: () => setPage(0) };
}

// Los POST de estos recursos no tienen clave idempotente: ante una respuesta incierta se fuerza la revisión.
function SafeForm({ title, close, saved, action, children, submitLabel = 'Guardar' }) {
  const [uncertain, setUncertain] = useState(false);
  return <FormDialog title={title} close={() => close(uncertain)} onSaved={saved} submitLabel={submitLabel} submitDisabled={uncertain}
    onSave={async form => { try { return await action(form); } catch (e) { if (!e.status || e.status >= 500 || e.status === 401) setUncertain(true); throw e; } }}>
    {uncertain && <p role="status">No se pudo confirmar el resultado. Cerrá y revisá los registros antes de repetir la operación.</p>}{children}
  </FormDialog>;
}
function ReportForm({ areas, close, saved }) {
  return <SafeForm title="Reportar condición insegura" close={close} saved={saved} action={async form => {
    const body = { areaId: form.get('areaId'), ubicacion: form.get('ubicacion').trim(), descripcion: form.get('descripcion').trim(), evidencias: [] };
    if (!body.ubicacion || !body.descripcion) throw Object.assign(new Error('Ingresá ubicación y descripción.'), { status: 400 });
    const image = form.get('imagen');
    if (!image?.size) return post('reportes-seguridad', body);
    if (image.size > 5 * 1024 * 1024 || !['image/png', 'image/jpeg'].includes(image.type)) throw Object.assign(new Error('La imagen debe ser JPEG o PNG de hasta 5 MiB.'), { status: 400 });
    const csrf = await api('/api/v1/csrf'); const payload = new FormData();
    payload.set('reporte', new Blob([JSON.stringify(body)], { type: 'application/json' })); payload.set('imagen', image);
    return api('/api/v1/reportes-seguridad', { method: 'POST', headers: { [csrf.headerName]: csrf.token }, body: payload });
  }}>
    <Select label="Área" name="areaId" required options={opts(areas)} />
    <label>Ubicación<input name="ubicacion" required /></label><label>Descripción<textarea name="descripcion" required /></label>
    <label>Imagen opcional (JPEG o PNG, máximo 5 MiB)<input name="imagen" type="file" accept="image/jpeg,image/png" /></label>
  </SafeForm>;
}
function ReportDetail({ report, security, close, changed }) {
  const [action, setAction] = useState(null);
  const load = useCallback(async signal => {
    const [current, attachments, history] = await Promise.all([
      api(`/api/v1/reportes-seguridad/${report.id}`, { signal }),
      collection(`reportes-seguridad/${report.id}/adjuntos`, signal),
      security ? api(`/api/v1/reportes-seguridad/${report.id}/historial`, { signal }) : null,
    ]); return { current, attachments, history };
  }, [report.id, security]);
  const request = useRequest(load);
  const done = () => { setAction(null); request.refresh(); changed(); };
  const finish = uncertain => { setAction(null); if (uncertain) { request.refresh(); changed(); } };
  return <Panel title="Detalle del reporte" meta={<button onClick={close}>Cerrar detalle</button>}>
    <Query request={request}>{data => <>
      <p>{data.current.descripcion} · {data.current.ubicacion} · {data.current.estado}</p>
      <h3>Evidencias</h3>{data.attachments.length ? data.attachments.map(a => <p key={a.id}>{a.nombre} {a.archivo === `/api/v1/reportes-seguridad/${report.id}/adjuntos/${a.id}/imagen` && <a href={a.archivo} target="_blank" rel="noreferrer">Ver imagen</a>}</p>) : <p>Sin evidencias.</p>}
      {security && <><button onClick={() => setAction('action')}>Asignar acción</button><button onClick={() => setAction('suspend')}>Suspender actividad</button>
        <h3>Historial</h3>{(data.history?.eventos || []).map(e => <p key={`${e.tipo}-${e.registroId}`}>
          {showDate(e.ocurridoEn)} · {e.tipo} · {e.actorId || 'Sin responsable registrado'} {e.accion?.descripcion || e.suspension?.motivo || ''}
          {e.accion && <span> · Responsable {e.accion.responsableId} · Fecha objetivo {e.accion.fechaObjetivo || 'Sin fecha'} · {e.accion.estado}</span>}
          {e.suspension && <span> · Área {e.suspension.areaId} {e.suspension.lineaId && <> · <a href={`#linea/${encodeURIComponent(e.suspension.lineaId)}`}>Ver línea</a></>} {e.suspension.operacionOrdenId && `· Operación ${e.suspension.operacionOrdenId}`}</span>}
          {canResume(data.history?.eventos || [], e) &&
            <button onClick={() => setAction({ resume: e.registroId })}>Reanudar</button>}</p>)}</>}
      {action === 'action' && <SafeForm title="Asignar acción" close={finish} saved={done} action={f => post('acciones-seguridad', { reporteId: report.id,
        accion: f.get('accion'), responsableId: f.get('responsableId'), fechaObjetivo: f.get('fechaObjetivo') || null })}>
        <label>Acción<textarea name="accion" required /></label><label>ID de usuario responsable<input name="responsableId" required /></label>
        <label>Fecha objetivo<input type="date" name="fechaObjetivo" /></label>
      </SafeForm>}
      {action === 'suspend' && <SuspensionForm report={report} close={finish} saved={done} />}
      {action?.resume && <SafeForm title="Reanudar actividad" close={finish} saved={done} submitLabel="Confirmar reanudación"
        action={() => post(`reportes-seguridad/${report.id}/suspensiones/${action.resume}/reanudar`, {})}>
        <p>Confirmá la reanudación de esta suspensión.</p>
      </SafeForm>}
    </>}</Query>
  </Panel>;
}
function SuspensionForm({ report, close, saved }) {
  const [scope, setScope] = useState('');
  return <SafeForm title="Suspender actividad" close={close} saved={saved} action={f => post(`reportes-seguridad/${report.id}/suspensiones`, {
    areaId: scope === 'area' ? report.areaId : null, lineaId: scope === 'linea' ? f.get('id') : null,
    operacionOrdenId: scope === 'operacion' ? f.get('id') : null, motivo: f.get('motivo') })}>
    <Select label="Alcance" required value={scope} onChange={e => setScope(e.target.value)} options={[["area", 'Toda el área del reporte'], ['linea', 'Línea'], ['operacion', 'Operación de orden']]} />
    {scope === 'area' && <p>Se suspenderá toda el área {report.areaId}.</p>}
    {['linea', 'operacion'].includes(scope) && <label>ID de {scope === 'linea' ? 'línea' : 'operación de orden'}<input name="id" required /></label>}
    <label>Motivo<textarea name="motivo" required /></label>
  </SafeForm>;
}
function Safety({ session }) {
  const [selected, setSelected] = useState(null), [creating, setCreating] = useState(false), [generation, setGeneration] = useState(0);
  const reports = usePaged('reportes-seguridad');
  const areas = useRequest(useCallback(signal => collection('areas', signal), []));
  const security = session.roles.includes('SEGURIDAD_INDUSTRIAL');
  const reload = () => { reports.request.refresh(); setGeneration(x => x + 1); };
  return <><Panel title="Reportes de seguridad" meta={<button onClick={() => setCreating(true)}>Reportar condición insegura</button>}>
    <Query request={reports.request}>{result => <><Table caption="Reportes" headers={['Fecha', 'Área', 'Ubicación', 'Descripción', 'Estado', 'Acción']} rows={result.content} empty="No hay reportes visibles."
      row={r => <tr key={r.id}><td>{showDate(r.reportadoEn)}</td><td>{areas.data?.find(a => a.id === r.areaId)?.nombre || r.areaId}</td><td>{r.ubicacion}</td><td>{r.descripcion}</td><td>{r.estado}</td><td><button onClick={() => setSelected(r)}>Ver detalle</button></td></tr>} />{reports.paging(result)}</>}</Query>
  </Panel>
  {selected && <ReportDetail key={`${selected.id}-${generation}`} report={selected} security={security} close={() => setSelected(null)} changed={reload} />}
  {creating && <Query request={areas}>{data => <ReportForm areas={data.filter(a => a.activo)} close={uncertain => { setCreating(false); if (uncertain) reload(); }} saved={() => { setCreating(false); reload(); }} />}</Query>}
  </>;
}

const catalogResource = { recursos: 'recursos-ambientales', tipos: 'tipos-residuo' };
function CatalogForm({ resource, item, close, saved }) {
  return <SafeForm title={item ? 'Editar catálogo' : 'Nuevo elemento'} close={close} saved={saved} action={f => {
    const body = { codigo: f.get('codigo').trim(), nombre: f.get('nombre').trim(), unidad: f.get('unidad').trim(), activo: f.get('activo') === 'true' };
    if (!body.codigo || !body.nombre || !body.unidad) throw Object.assign(new Error('Completá los campos.'), { status: 400 });
    return item ? put(`${resource}/${item.id}`, body) : post(resource, body);
  }}>
    <label>Código<input name="codigo" required defaultValue={item?.codigo || ''} /></label><label>Nombre<input name="nombre" required defaultValue={item?.nombre || ''} /></label>
    <label>Unidad<input name="unidad" required defaultValue={item?.unidad || ''} /></label>
    <Select label="Estado" name="activo" required defaultValue={item?.activo === false ? 'false' : 'true'} options={[["true", 'Activo'], ['false', 'Inactivo']]} />
  </SafeForm>;
}
function Catalog({ resource, title }) {
  const [item, setItem] = useState(null); const list = usePaged(resource);
  const close = uncertain => { setItem(null); if (uncertain) list.request.refresh(); };
  return <Panel title={title} meta={<button onClick={() => setItem({})}>Nuevo</button>}>
    <Query request={list.request}>{result => <><Table caption={title} rows={result.content} headers={['Código', 'Nombre', 'Unidad', 'Estado', 'Acción']} empty="Sin registros."
      row={r => <tr key={r.id}><td>{r.codigo}</td><td>{r.nombre}</td><td>{r.unidad}</td><td>{r.activo ? 'Activo' : 'Inactivo'}</td><td><button onClick={() => setItem(r)}>Editar</button></td></tr>} />{list.paging(result)}</>}</Query>
    {item && <CatalogForm resource={resource} item={item.id ? item : null} close={close} saved={() => { setItem(null); list.request.refresh(); }} />}
  </Panel>;
}
function EnvironmentalForm({ kind, item, catalogs, areas, close, saved }) {
  const consumption = kind === 'consumo';
  const [selected, setSelected] = useState(item?.recursoId || item?.tipoId || '');
  const [unit, setUnit] = useState(item?.unidad || '');
  const loadUnits = useCallback(signal => consumption && selected
    ? api(`/api/v1/recursos-ambientales/${selected}/unidades`, { signal }, readExact) : Promise.resolve(null), [consumption, selected]);
  const units = useRequest(loadUnits);
  return <SafeForm title={`${item ? 'Editar' : 'Registrar'} ${kind}`} close={close} saved={saved} action={f => {
    const quantity = f.get('cantidad').trim().replace(',', '.');
    if (!/^\d+(?:\.\d+)?$/.test(quantity) || (!consumption && !/[1-9]/.test(quantity))) throw Object.assign(new Error('Ingresá una cantidad válida.'), { status: 400 });
    const common = { areaId: f.get('areaId'), cantidad: quantity, unidad: f.get('unidad').trim(), tipoDato: f.get('tipoDato') || null };
    let body;
    if (consumption) {
      const periodoInicio = item && f.get('inicio') === local(item.periodoInicio) ? item.periodoInicio : iso(f.get('inicio'));
      const periodoFin = item && f.get('fin') === local(item.periodoFin) ? item.periodoFin : iso(f.get('fin'));
      if (Date.parse(periodoFin) <= Date.parse(periodoInicio)) throw Object.assign(new Error('El fin debe ser posterior al inicio.'), { status: 400 });
      body = { ...common, recursoId: selected, periodoInicio, periodoFin, fuente: f.get('fuente').trim() };
    } else body = { ...common, tipoId: selected, generadoEn: item && f.get('generadoEn') === local(item.generadoEn) ? item.generadoEn : iso(f.get('generadoEn')) };
    const resource = consumption ? 'registros-consumo' : 'registros-residuo';
    return item ? put(`${resource}/${item.id}`, body) : post(resource, body);
  }}>
    <Select label={consumption ? 'Recurso' : 'Tipo de residuo'} required value={selected} onChange={e => { setSelected(e.target.value); setUnit(catalogs.find(c => c.id === e.target.value)?.unidad || ''); }} options={opts(catalogs.filter(c => c.activo || c.id === selected))} />
    <Select label="Área" name="areaId" required defaultValue={item?.areaId || ''} options={opts(areas)} />
    <label>Cantidad<input name="cantidad" inputMode="decimal" required defaultValue={item?.cantidad ?? ''} /></label>
    <label>Unidad<input name="unidad" required value={unit} onChange={e => setUnit(e.target.value)} /></label>
    {consumption && selected && <>{units.error ? <p>No se pudieron consultar las unidades permitidas.</p> : units.data &&
      <small>Unidades permitidas: {Object.keys(units.data.factores || {}).join(', ') || units.data.unidad}</small>}</>}
    <Select label="Tipo de dato" name="tipoDato" required={consumption} placeholder={consumption ? 'Selecciona una opción' : 'Sin clasificar'} defaultValue={item?.tipoDato || ''} options={[["MEDIDO", 'Medido'], ['ESTIMADO', 'Estimado']]} />
    {consumption ? <><label>Inicio<input type="datetime-local" name="inicio" required defaultValue={local(item?.periodoInicio)} /></label>
      <label>Fin<input type="datetime-local" name="fin" required defaultValue={local(item?.periodoFin)} /></label>
      <label>Fuente<input name="fuente" required defaultValue={item?.fuente || ''} /></label></> :
      <label>Fecha y hora de generación<input type="datetime-local" name="generadoEn" required defaultValue={local(item?.generadoEn)} /></label>}
  </SafeForm>;
}
function ResidueHistory({ item, close, changed }) {
  const [creating, setCreating] = useState(false), [stage, setStage] = useState('');
  const history = usePaged(`registros-residuo/${item.id}/seguimientos`);
  return <Panel title="Seguimiento de residuo" meta={<button onClick={close}>Cerrar</button>}>
    {!item.destinoFinal && <button onClick={() => setCreating(true)}>Registrar etapa</button>}
    <Query request={history.request}>{result => <><Table caption="Etapas" headers={['Etapa', 'Origen', 'Ubicación', 'Fecha', 'Responsable']} rows={result.content} empty="Sin etapas registradas."
      row={r => <tr key={r.id}><td>{r.etapa}</td><td>{r.origen || '—'}</td><td>{r.ubicacion}</td><td>{showDate(r.ocurridoEn)}</td><td>{r.responsableId}</td></tr>} />{history.paging(result)}</>}</Query>
    {creating && <SafeForm title="Registrar etapa" close={uncertain => { setCreating(false); if (uncertain) { history.request.refresh(); changed(); } }} saved={() => { setCreating(false); history.request.refresh(); changed(); }} action={f => post(`registros-residuo/${item.id}/seguimientos`, {
      etapa: stage, origen: f.get('origen')?.trim() || null, ubicacion: f.get('ubicacion'), ocurridoEn: iso(f.get('ocurridoEn')) })}>
      <Select label="Etapa" required value={stage} onChange={e => setStage(e.target.value)} options={[["ALMACENAMIENTO", 'Almacenamiento'], ['TRASLADO', 'Traslado'], ['DESTINO_FINAL', 'Destino final']]} />
      {stage === 'TRASLADO' && <label>Origen<input name="origen" required /></label>}<label>Ubicación<input name="ubicacion" required /></label>
      <label>Fecha y hora<input type="datetime-local" name="ocurridoEn" required /></label>
    </SafeForm>}
  </Panel>;
}
function EnvironmentalRecords({ kind, areas }) {
  const consumption = kind === 'consumo', resource = consumption ? 'registros-consumo' : 'registros-residuo';
  const catalogName = consumption ? 'recursos-ambientales' : 'tipos-residuo';
  const [item, setItem] = useState(null), [history, setHistory] = useState(null), [filters, setFilters] = useState({});
  const [reconciling, setReconciling] = useState(false), [reviewMessage, setReviewMessage] = useState(false);
  const filterForm = useRef(null);
  const list = usePaged(`${resource}/consulta`, filters);
  const catalogs = useRequest(useCallback(signal => collection(catalogName, signal), [catalogName]));
  useEffect(() => { if (list.request.data) setReconciling(false); }, [list.request.data]);
  const close = uncertain => {
    setItem(null);
    if (uncertain) {
      setHistory(null); setReconciling(true); setReviewMessage(true);
      filterForm.current?.reset(); setFilters({}); list.reset(); list.request.refresh();
    }
  };
  return <><Panel title={consumption ? 'Consumos' : 'Residuos'} meta={<button disabled={reconciling} onClick={() => setItem({})}>Registrar</button>}>
    {reviewMessage && <p role="status">Se quitaron los filtros. Revisá los registros y sus páginas para comprobar el resultado antes de repetirlo.</p>}
    <form ref={filterForm} className="filter-bar" onSubmit={e => { e.preventDefault(); const f = new FormData(e.currentTarget); const next = {};
      for (const key of ['areaId', consumption ? 'recursoId' : 'tipoId']) if (f.get(key)) next[key] = f.get(key);
      if (f.get('desde')) next.desde = iso(f.get('desde')); if (f.get('hasta')) next.hasta = iso(f.get('hasta'));
      list.reset(); setFilters(next); }}>
      <Select label="Área" name="areaId" placeholder="Todas" disabled={reconciling} options={opts(areas)} />
      <Select label={consumption ? 'Recurso' : 'Tipo de residuo'} name={consumption ? 'recursoId' : 'tipoId'} placeholder="Todos" disabled={reconciling} options={opts(catalogs.data)} />
      <label>Desde<input type="datetime-local" name="desde" disabled={reconciling} /></label><label>Hasta<input type="datetime-local" name="hasta" disabled={reconciling} /></label><button disabled={reconciling}>Filtrar</button>
    </form>
    {reconciling ? list.request.error ? <Notice error={list.request.error} retry={list.request.refresh} /> : <p role="status">Actualizando registros…</p> : <Query request={list.request}>{result => { const page = consumption ? result.registros : result; return <>
      {consumption && (result.totales || []).map(t => <p key={t.recursoId}>Recurso {t.recursoId} · Total {show(t.cantidadTotal)} {t.unidad} · Medido {show(t.cantidadMedida)} · Estimado {show(t.cantidadEstimada)} · Sin clasificar {show(t.cantidadSinClasificar)} · Excluidos {show(t.registrosExcluidos)}</p>)}
      <Table caption={kind} headers={[consumption ? 'Recurso' : 'Residuo', 'Área', 'Cantidad', consumption ? 'Período' : 'Generación', 'Tipo', 'Fuente o destino', 'Acciones']} rows={page.content} empty="No hay registros visibles."
        row={r => <tr key={r.id}><td>{catalogs.data?.find(c => c.id === (r.recursoId || r.tipoId))?.nombre || r.recursoId || r.tipoId}<small className="code block">{r.id}</small></td><td>{areas.find(a => a.id === r.areaId)?.nombre || r.areaId}</td><td>{show(r.cantidad)} {r.unidad}</td><td>{showDate(r.periodoInicio || r.generadoEn)}{consumption && <> — {showDate(r.periodoFin)}</>}</td><td>{r.tipoDato || 'Sin clasificar'}</td><td>{consumption ? r.fuente : r.destinoFinal || 'Sin destino final'}</td>
          <td><button disabled={list.request.pending} onClick={() => setItem(r)}>Editar</button>{!consumption && <button disabled={list.request.pending} onClick={() => setHistory(r)}>Seguimiento</button>}</td></tr>} />{list.paging(page)}</>; }}</Query>}
  </Panel>
  {item && <Query request={catalogs}>{rows => <EnvironmentalForm kind={kind} item={item.id ? item : null} catalogs={rows} areas={areas} close={close} saved={() => { setItem(null); list.request.refresh(); }} />}</Query>}
  {history && !list.request.pending && <ResidueHistory item={list.request.data?.content?.find(r => r.id === history.id) || history} close={() => setHistory(null)} changed={() => { setHistory(null); list.request.refresh(); }} />}
  </>;
}
function Environment() {
  const [tab, setTab] = useState('consumo'); const areas = useRequest(useCallback(signal => collection('areas', signal), []));
  return <><div className="view-tabs">{[['consumo', 'Consumos'], ['residuo', 'Residuos'], ['recursos', 'Recursos'], ['tipos', 'Tipos de residuo']].map(([key, title]) =>
    <button key={key} aria-pressed={tab === key} onClick={() => setTab(key)}>{title}</button>)}</div>
    <Query request={areas}>{rows => tab in catalogResource ? <Catalog key={tab} resource={catalogResource[tab]} title={tab === 'recursos' ? 'Recursos ambientales' : 'Tipos de residuo'} />
      : <EnvironmentalRecords key={tab} kind={tab} areas={rows} />}</Query></>;
}
export function SafetyEnvironment({ session }) {
  const [tab, setTab] = useState('seguridad');
  if (!session) return <p>Cargando sesión…</p>;
  const environment = session.roles.includes('AMBIENTE');
  return <><Heading title="Seguridad y ambiente" description="Reportes de seguridad, consumos y residuos." />
    <div className="view-tabs"><button aria-pressed={tab === 'seguridad'} onClick={() => setTab('seguridad')}>Seguridad</button>
      {environment && <button aria-pressed={tab === 'ambiente'} onClick={() => setTab('ambiente')}>Ambiente</button>}</div>
    {tab === 'seguridad' ? <Safety session={session} /> : environment && <Environment />}</>;
}
