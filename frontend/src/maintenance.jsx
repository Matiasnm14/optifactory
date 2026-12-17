import { useCallback, useState } from 'react';
import { api, collection, post, put, useRequest } from './api.js';
import { showDate } from './metrics.js';
import { FormDialog, Panel, Query, Select, Table } from './ui.jsx';
import { saveMaintenanceWork } from './maintenance-work.js';
import { changedEstimate, pageForResource, updateSparePart } from './maintenance-state.js';

const maintenanceRole = session => session?.roles.some(role => ['MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO'].includes(role));
const requesterRole = session => session?.roles.some(role => ['OPERACION', 'MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO'].includes(role));
const label = item => [item.codigo, item.nombre].filter(Boolean).join(' · ') || item.id;

function EntityField({ name, title, items, required = false, value, onChange }) {
  const binding = onChange ? { value: value || '', onChange } : { defaultValue: value || '' };
  if (!items) return <label>{title} (ID)<input name={name} required={required} {...binding} /></label>;
  return <Select name={name} label={title} required={required} {...binding}
    options={items.map(item => [item.id, label(item)])} />;
}

function usePage(resource, version) {
  const [position, setPosition] = useState({ resource, page: 0 });
  const page = pageForResource(position, resource);
  const setPage = next => setPosition({ resource, page: next });
  const load = useCallback(signal => api(`/api/v1/${resource}?` + new URLSearchParams({ page, size: 20 }), { signal }), [resource, page, version]);
  const request = useRequest(load);
  const navigation = result => <nav aria-label="Páginas">
    <button disabled={page === 0 || request.pending} onClick={() => setPage(page - 1)}>Anterior</button>
    <span> Página {page + 1} de {result.page.totalPages || 1} </span>
    <button disabled={request.pending || page + 1 >= result.page.totalPages} onClick={() => setPage(page + 1)}>Siguiente</button>
  </nav>;
  return { request, navigation };
}

function RequestForm({ machine, stops, close, saved }) {
  return <FormDialog title="Solicitar mantenimiento" close={close} onSaved={saved} submitLabel="Enviar solicitud"
    onSave={form => post('solicitudes-mantenimiento', { maquinaId: machine?.id || form.get('maquinaId'), paradaId: form.get('paradaId') || null,
      descripcion: form.get('descripcion') })}>
    {machine ? <p>{label(machine)}</p> : <label>Identificador de la máquina<input name="maquinaId" required /></label>}
    {stops && machine && <Select name="paradaId" label="Parada relacionada" placeholder="Sin parada" options={stops.filter(s => s.maquinaId === machine.id)
      .map(s => [s.id, `${showDate(s.inicio)} · ${s.descripcion || s.id}`])} />}
    <label>Descripción<textarea name="descripcion" required rows={3} /></label>
  </FormDialog>;
}

function AssignmentForm({ intervention, request, people, close, saved }) {
  return <FormDialog title={intervention ? 'Actualizar asignación' : 'Crear intervención'} close={close} onSaved={saved}
    onSave={form => {
      const date = form.get('fechaObjetivo');
      const fields = { tecnicoId: form.get('tecnicoId'), prioridad: form.get('prioridad'),
        fechaObjetivo: intervention?.fechaObjetivo && date === localInput(intervention.fechaObjetivo)
          ? intervention.fechaObjetivo : new Date(date).toISOString() };
      return intervention ? put(`intervenciones/${intervention.id}`, fields)
        : post('intervenciones', { ...fields, maquinaId: request.maquinaId, solicitudId: request.id });
    }}>
    <EntityField name="tecnicoId" title="Técnico" required items={people?.filter(p => p.activo)} value={intervention?.tecnicoId} />
    <label>Prioridad<input name="prioridad" required defaultValue={intervention?.prioridad || ''} /></label>
    <label>Fecha y hora objetivo<input name="fechaObjetivo" type="datetime-local" required
      defaultValue={intervention?.fechaObjetivo ? localInput(intervention.fechaObjetivo) : ''} /></label>
  </FormDialog>;
}

function localInput(value) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  const pad = number => String(number).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

function WorkForm({ intervention, articles, stores, lots, session, close, saved }) {
  const storageKey = `mantenimiento:trabajo:${session.usuarioId}:${intervention.id}`;
  const pending = JSON.parse(sessionStorage.getItem(storageKey) || 'null');
  const original = pending?.body;
  const [parts, setParts] = useState(original?.repuestos ?? []);
  const update = (index, key, value) => setParts(rows => updateSparePart(rows, index, key, value));
  return <FormDialog title="Registrar trabajo" close={close} onSaved={saved} submitLabel="Registrar trabajo" onSave={async form => {
    const body = original ?? { diagnostico: form.get('diagnostico'), actividades: form.get('actividades'),
      repuestos: parts.map(part => ({ articuloId: part.articuloId, almacenId: part.almacenId,
        loteId: part.loteId || null, cantidad: part.cantidad })) };
    return saveMaintenanceWork({ storage: sessionStorage, storageKey, body, newKey: () => crypto.randomUUID(),
      send: payload => post(`intervenciones/${intervention.id}/trabajos`, payload) });
  }}>
    {pending ? <><p>El envío anterior quedó pendiente. Reintentá con los datos conservados.</p>
      <p>Diagnóstico: {original.diagnostico}</p><p>Actividades: {original.actividades}</p>
      <ul>{original.repuestos.map((part, index) => <li key={index}>
        Artículo {part.articuloId} · Almacén {part.almacenId} · Lote {part.loteId || 'Sin lote'} · Cantidad {part.cantidad}
      </li>)}</ul></> : <>
    <label>Diagnóstico<textarea name="diagnostico" required defaultValue={original?.diagnostico || ''} /></label>
    <label>Actividades<textarea name="actividades" required defaultValue={original?.actividades || ''} /></label>
    <h3>Repuestos utilizados</h3>
    {parts.map((part, index) => <fieldset key={index}>
      <legend>Repuesto {index + 1}</legend>
      <EntityField title="Artículo" required items={articles?.filter(a => a.activo)} value={part.articuloId}
        onChange={e => update(index, 'articuloId', e.target.value)} name={`articulo-${index}`} />
      <EntityField title="Almacén" required items={stores?.filter(s => s.activo)} value={part.almacenId}
        onChange={e => update(index, 'almacenId', e.target.value)} name={`almacen-${index}`} />
      <EntityField title="Lote, si corresponde" items={lots?.filter(l => l.articuloId === part.articuloId)} value={part.loteId}
        onChange={e => update(index, 'loteId', e.target.value)} name={`lote-${index}`} />
      <label>Cantidad<input type="number" min="0" step="any" required value={part.cantidad || ''}
        onChange={e => update(index, 'cantidad', e.target.value)} /></label>
      <button type="button" onClick={() => setParts(rows => rows.filter((_, i) => i !== index))}>Quitar repuesto</button>
    </fieldset>)}
    <button type="button" onClick={() => setParts(rows => [...rows, { articuloId: '', almacenId: '', loteId: '', cantidad: '' }])}>Agregar repuesto</button>
    </>}
  </FormDialog>;
}

function EstimateForm({ intervention, estimate, close, saved }) {
  return <FormDialog title={estimate ? 'Actualizar estimación' : 'Registrar estimación'} close={close} onSaved={saved}
    onSave={form => {
      const date = form.get('finalizacionEstimada');
      if (!changedEstimate(date, estimate && localInput(estimate.finalizacionEstimada))) {
        throw new Error('Seleccioná una fecha y hora diferentes de la estimación vigente.');
      }
      const body = { finalizacionEstimada: new Date(date).toISOString(), motivo: form.get('motivo') || null };
      return estimate ? put(`estimaciones-reparacion/${estimate.id}`, body)
        : post('estimaciones-reparacion', { ...body, intervencionId: intervention.id });
    }}>
    <label>Fecha y hora prevista<input name="finalizacionEstimada" type="datetime-local" required
      defaultValue={estimate?.finalizacionEstimada ? localInput(estimate.finalizacionEstimada) : ''} /></label>
    <label>Motivo {estimate ? '(obligatorio)' : '(opcional)'}<textarea name="motivo" required={Boolean(estimate)} /></label>
  </FormDialog>;
}

function InterventionDetail({ intervention, data, session, version, changed }) {
  const [dialog, setDialog] = useState(null);
  const load = useCallback(async signal => {
    const [jobs, history, estimates] = await Promise.all([
      collection(`intervenciones/${intervention.id}/trabajos`, signal),
      collection(`intervenciones/${intervention.id}/historial-estados`, signal),
      collection('estimaciones-reparacion', signal, { intervencionId: intervention.id }),
    ]);
    return { jobs, history, estimates };
  }, [intervention.id, version]);
  const query = useRequest(load);
  const close = () => setDialog(null);
  const saved = () => { close(); changed(); };
  const pendingWork = Boolean(sessionStorage.getItem(`mantenimiento:trabajo:${session.usuarioId}:${intervention.id}`));
  return <section><h3>Intervención {intervention.id}</h3>
    <p>Estado {intervention.estado || 'Sin verificar'} · Prioridad {intervention.prioridad || 'Sin registrar'}</p>
    <p>Técnico {data.personas?.find(p => p.id === intervention.tecnicoId)?.nombre || intervention.tecnicoId || 'Sin registrar'} · Fecha objetivo {showDate(intervention.fechaObjetivo)}</p>
    <Query request={query}>{details => {
      const estimate = details.estimates[0];
      return <>
        <p>Fin previsto {estimate ? showDate(estimate.finalizacionEstimada) : 'Sin estimación'}</p>
        {intervention.estado === 'ASIGNADA' && <button onClick={() => setDialog('assignment')}>Editar asignación</button>}
        {(pendingWork || ['ASIGNADA', 'EN_CURSO'].includes(intervention.estado)) && <button onClick={() => setDialog('work')}>
          {pendingWork ? 'Reintentar trabajo pendiente' : 'Registrar trabajo'}</button>}
        {intervention.estado === 'EN_CURSO' && <><button onClick={() => setDialog('esperar')}>Poner en espera</button>
          <button onClick={() => setDialog('complete')}>Completar intervención</button></>}
        {intervention.estado === 'EN_ESPERA' && <button onClick={() => setDialog('reanudar')}>Reanudar trabajo</button>}
        <button onClick={() => setDialog('estimate')}>{estimate ? 'Actualizar estimación' : 'Registrar estimación'}</button>
        <h4>Trabajos registrados</h4>
        {details.jobs.length ? <ul>{details.jobs.map(job => <li key={job.id}>
          {showDate(job.registradoEn)} · {job.responsableId} · {job.diagnostico} · {job.actividades}
          {(job.repuestos || []).map((part, i) => <div key={i}>Repuesto {part.articuloId} · {part.cantidad} {part.unidad || ''} · Almacén {part.almacenId || 'Sin registrar'} · Lote {part.loteId || 'Sin lote'} · Movimiento {part.movimientoId || 'Sin registrar'}</div>)}
        </li>)}</ul> : <p>Sin trabajos registrados.</p>}
        <h4>Historial de estados</h4>
        {details.history.length ? <ul>{details.history.map(item => <li key={item.id}>{showDate(item.cambiadoEn)} · {item.estadoAnterior || 'Inicio'} → {item.estadoNuevo} · {item.responsableId || 'Sin responsable'}</li>)}</ul> : <p>Sin historial.</p>}
        <h4>Historial de estimaciones</h4>
        {details.estimates.length ? <ul>{details.estimates.map(item => <li key={item.id}>{showDate(item.finalizacionEstimada)} · Registrada {showDate(item.registradaEn)} · {item.autorId || 'Sin autor'} {item.motivo && `· ${item.motivo}`}</li>)}</ul> : <p>Sin estimaciones registradas.</p>}
        {dialog === 'assignment' && <AssignmentForm intervention={intervention} people={data.personas} close={close} saved={saved} />}
        {dialog === 'work' && <WorkForm intervention={intervention} articles={data.articulos} stores={data.almacenes} lots={data.lotes} session={session} close={close} saved={saved} />}
        {dialog === 'estimate' && <EstimateForm intervention={intervention} estimate={estimate} close={close} saved={saved} />}
        {['esperar', 'reanudar'].includes(dialog) && <FormDialog title={dialog === 'esperar' ? 'Poner en espera' : 'Reanudar trabajo'} close={close} onSaved={saved}
          submitLabel="Confirmar" onSave={() => post(`intervenciones/${intervention.id}/${dialog}`, {})}>
          <p>Confirmá el cambio de estado de la intervención.</p>
        </FormDialog>}
        {dialog === 'complete' && <FormDialog title="Completar intervención" close={close} onSaved={saved} submitLabel="Completar"
          onSave={form => post(`intervenciones/${intervention.id}/completar`, { verificacion: form.get('verificacion'), resultado: form.get('resultado') })}>
          <label>Verificación<textarea name="verificacion" required /></label><label>Resultado<textarea name="resultado" required /></label>
          <p>El retorno de la máquina se gestiona por separado.</p>
        </FormDialog>}
      </>;
    }}</Query>
  </section>;
}

export function Maintenance({ machine, stops, session, onChanged }) {
  const canMaintain = maintenanceRole(session);
  const [version, setVersion] = useState(0);
  const [tab, setTab] = useState(canMaintain ? 'pendientes' : 'mias');
  const [dialog, setDialog] = useState(null);
  const [selected, setSelected] = useState(null);
  const [intervention, setIntervention] = useState(null);
  const load = useCallback(async signal => {
    const names = canMaintain ? ['personas', 'articulos', 'almacenes', 'lotes', 'intervenciones'] : [];
    const entries = await Promise.all(names.map(async name => {
      try { return [name, await collection(name, signal)]; }
      catch (error) { if (error.status === 403) return [name, null]; throw error; }
    }));
    return Object.fromEntries(entries);
  }, [canMaintain, version]);
  const data = useRequest(load);
  const requests = usePage(tab === 'todas' ? 'solicitudes-mantenimiento' : `solicitudes-mantenimiento/${tab}`, version);
  const changed = () => { setVersion(n => n + 1); onChanged(); };
  if (!requesterRole(session)) return null;
  return <Panel title="Solicitudes e intervenciones">
    <button onClick={() => setDialog('request')}>Solicitar mantenimiento</button>
    {canMaintain && <><button onClick={() => setTab('pendientes')}>Solicitudes pendientes</button>
      <button onClick={() => setTab('todas')}>Todas las solicitudes</button>
      <button onClick={() => setTab('mias')}>Mis solicitudes</button></>}
    <Query request={data}>{catalog => <>
      <Query request={requests.request}>{result => <>
        <Table caption="Solicitudes de mantenimiento" headers={['Equipo', 'Descripción', 'Estado', 'Fecha', 'Acciones']}
          rows={result.content} empty="No hay solicitudes visibles." row={item => <tr key={item.id}>
            <td>{item.maquinaId}</td><td>{item.descripcion}</td><td>{item.estado}</td><td>{showDate(item.creadaEn)}</td>
            <td><button onClick={() => { setSelected(item); setIntervention(null); }}>Ver solicitud</button></td>
          </tr>} />
        {requests.navigation(result)}
      </>}</Query>
      {selected && <section><h3>Solicitud {selected.id}</h3><p>{selected.descripcion} · {selected.estado}</p>
        {canMaintain && <>
          {selected.estado === 'PENDIENTE' && <button onClick={() => setDialog('attend')}>Marcar atendida</button>}
          <button onClick={() => setDialog('create')}>Crear intervención</button>
          <h4>Intervenciones</h4>
          {(catalog.intervenciones || []).filter(i => i.solicitudId === selected.id).map(i => <button key={i.id} onClick={() => setIntervention(i)}>{i.estado} · {i.id}</button>)}
          {intervention && <InterventionDetail intervention={(catalog.intervenciones || []).find(i => i.id === intervention.id) || intervention}
            data={catalog} session={session} version={version} changed={changed} />}
        </>}
      </section>}
      {dialog === 'request' && <RequestForm machine={machine} stops={stops} close={() => setDialog(null)} saved={() => { setDialog(null); changed(); }} />}
      {dialog === 'create' && selected && <AssignmentForm request={selected} people={catalog.personas} close={() => setDialog(null)} saved={() => { setDialog(null); changed(); }} />}
      {dialog === 'attend' && selected && <FormDialog title="Marcar solicitud atendida" close={() => setDialog(null)} submitLabel="Confirmar"
        onSave={() => post(`solicitudes-mantenimiento/${selected.id}/atender`, {})}
        onSaved={result => { setSelected(result); setDialog(null); changed(); }}><p>Confirmá que la solicitud fue atendida.</p></FormDialog>}
    </>}</Query>
  </Panel>;
}
