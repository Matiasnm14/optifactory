import { useRef, useState } from 'react';
import { isLosslessNumber, parse } from 'lossless-json';
import { api, post, put, write } from './api.js';
import { byId, showDate, stateLabel } from './metrics.js';
import { Badge, FormDialog, Icon, Notice, Panel, Select, Table } from './ui.jsx';

const plans = 'planes-preventivos';
const reviews = 'revisiones-preventivas';
const machineName = m => [m.codigo, m.nombre].filter(Boolean).join(' · ') || m.id;
const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
export function readCounters(text) {
  return parse(text, (key, value) => isLosslessNumber(value)
    ? ['frecuenciaUso', 'lecturaBase', 'lecturaObjetivo'].includes(key) ? String(value) : Number(value) : value);
}

function local(value) {
  if (!value) return '';
  const date = new Date(value);
  return new Date(+date - date.getTimezoneOffset() * 60000).toISOString().slice(0, 19);
}

function instant(input, previous) {
  if (previous && local(previous).replace(/:00$/, '') === input) return previous;
  const value = new Date(input);
  if (!input || !Number.isFinite(+value) || !local(value).startsWith(input)) throw new Error('Revisa la fecha y hora local.');
  return value.toISOString();
}

export function planBody(form, item) {
  const base = { maquinaId: form.get('maquinaId'), tipoVencimiento: form.get('tipoVencimiento'),
    actividades: form.get('actividades').trim(), activo: form.has('activo') };
  if (base.tipoVencimiento === 'FECHA') return { ...base, frecuenciaTiempo: form.get('frecuenciaTiempo').trim(),
    fechaBase: instant(form.get('fechaBase'), item?.fechaBase) };
  return { ...base, contador: form.get('contador').trim(), frecuenciaUso: form.get('frecuenciaUso'), lecturaBase: form.get('lecturaBase') };
}

export function windowBody(form, item) {
  const inicioIndisponibilidad = instant(form.get('desde'), item?.inicioIndisponibilidad);
  const finIndisponibilidad = instant(form.get('hasta'), item?.finIndisponibilidad);
  if (Date.parse(inicioIndisponibilidad) >= Date.parse(finIndisponibilidad)) throw new Error('El fin debe ser posterior al inicio.');
  return { inicioIndisponibilidad, finIndisponibilidad };
}

function Dates({ item }) {
  return <>
    <label>Desde ({zone})<input required type="datetime-local" step="1" name="desde" defaultValue={local(item?.inicioIndisponibilidad)} /></label>
    <label>Hasta ({zone})<input required type="datetime-local" step="1" name="hasta" defaultValue={local(item?.finIndisponibilidad)} /></label>
  </>;
}

function PlanForm({ item, machines, close, saved }) {
  const [type, setType] = useState(item?.tipoVencimiento || 'FECHA');
  const [uncertain, setUncertain] = useState(false);
  return <FormDialog title={item ? 'Editar plan' : 'Nuevo plan'} close={close} onSaved={saved} submitDisabled={uncertain}
    onSave={async form => {
      const body = planBody(form, item);
      if (item) return put(plans + '/' + item.id, body);
      try { return await post(plans, body); }
      catch (e) {
        if (!e.status || e.status >= 500) {
          setUncertain(true);
          throw new Error('No se confirmó el alta. Cierra y actualiza la lista antes de repetirla.');
        }
        throw e;
      }
    }}>
    <Select label="Máquina" name="maquinaId" required defaultValue={item?.maquinaId || ''} options={machines} />
    <label>Actividades<textarea name="actividades" required defaultValue={item?.actividades} /></label>
    <Select label="Vencimiento" name="tipoVencimiento" required value={type} onChange={e => setType(e.target.value)}
      options={[['FECHA', 'Por fecha'], ['CONTADOR', 'Por contador']]} />
    {type === 'FECHA' ? <>
      <label>Fecha base ({zone})<input type="datetime-local" name="fechaBase" step="1" defaultValue={local(item?.fechaBase)} required /></label>
      <label>Intervalo<input name="frecuenciaTiempo" required placeholder="30 days" defaultValue={item?.frecuenciaTiempo} />
        <small>Ejemplos válidos en PostgreSQL · 7 days, 1 month, 12 hours</small></label>
    </> : <>
      <label>Contador<input required name="contador" defaultValue={item?.contador} /></label>
      <label>Lectura base<input required name="lecturaBase" type="number" min="0" step="any" defaultValue={item?.lecturaBase} /></label>
      <label>Frecuencia de uso<input required name="frecuenciaUso" type="number" min="0" step="any" defaultValue={item?.frecuenciaUso} /></label>
    </>}
    <label className="check"><input type="checkbox" name="activo" defaultChecked={item?.activo ?? true} /> Plan activo</label>
  </FormDialog>;
}

export async function currentWindowResult(version, requestVersion, load) {
  const result = await load();
  return requestVersion === version.current ? result : null;
}

function WindowSearch() {
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const version = useRef(0);
  async function search(e) {
    e.preventDefault();
    const requestVersion = ++version.current;
    setBusy(true); setError(null); setResult(null);
    try {
      const { inicioIndisponibilidad: desde, finIndisponibilidad: hasta } = windowBody(new FormData(e.currentTarget));
      const response = await currentWindowResult(version, requestVersion,
        () => api('/api/v1/' + reviews + '/ventanas?' + new URLSearchParams({ desde, hasta })));
      if (response !== null) setResult(response);
    } catch (problem) { if (requestVersion === version.current) setError(problem); } finally { setBusy(false); }
  }
  return <Panel title="Ventanas de mantenimiento">
    <form className="filter-bar" onSubmit={search} onChange={() => { version.current++; setResult(null); setError(null); }}>
      <Dates /><button disabled={busy}>Consultar ventanas</button>
    </form>
    {error && <Notice error={error} />}
    {result && <Table caption="Ventanas confirmadas" headers={['Máquina', 'Inicio', 'Fin', 'Actividades']} rows={result}
      empty="No hay ventanas confirmadas en el intervalo consultado." row={r => <tr key={r.revisionId}>
        <td>{r.maquinaNombre || r.maquinaCodigo}</td><td>{showDate(r.inicioIndisponibilidad)}</td>
        <td>{showDate(r.finIndisponibilidad)}</td><td>{r.actividades}</td></tr>} />}
  </Panel>;
}

export function Preventive({ data, maintain, refresh, showMachine }) {
  const [machine, setMachine] = useState('');
  const [status, setStatus] = useState('');
  const [action, setAction] = useState(null);
  const [evaluation, setEvaluation] = useState(null);
  const [message, setMessage] = useState('');
  const [version, setVersion] = useState(0);
  const machines = byId(data.maquinas);
  const options = [...machines.values()].map(m => [m.id, machineName(m)]);
  const close = () => setAction(null);
  const saved = result => {
    setEvaluation(action.kind === 'evaluate' ? result : null);
    setMessage(action.kind === 'evaluate' ? '' : 'Cambios guardados.');
    close(); setVersion(n => n + 1); refresh();
  };
  const item = action?.item;
  const list = (data[reviews] || []).filter(r => (!machine || r.maquinaId === machine) && (!status || status === r.estado));
  if (!maintain) return <WindowSearch />;
  return <>
    <Panel title="Planes preventivos" meta={<button className="primary" onClick={() => setAction({ kind: 'plan' })}><Icon name="plus" /> Nuevo plan</button>}>
      <div className="filter-bar">
        <Select label="Máquina" value={machine} placeholder="Todas" options={options}
          onChange={e => { setMachine(e.target.value); setEvaluation(null); }} />
        <button onClick={() => setAction({ kind: 'evaluate' })}>Evaluar vencimientos</button>
        <button onClick={() => { setMessage(''); setEvaluation(null); refresh(); }}>Actualizar</button>
      </div>
      {message && <p className="success" role="status">{message}</p>}
      {evaluation && <div className="alert-item" role="status">
        <p>Generadas {evaluation.generadas} · Existentes {evaluation.existentes} · Sin verificar {evaluation.noVerificables.length}</p>
        {evaluation.noVerificables.map(p => <p key={p.planId}>{p.maquinaNombre} · {p.contador} · {stateLabel(p.motivo)}</p>)}
      </div>}
      <Table caption="Planes" headers={['Máquina', 'Actividades', 'Frecuencia', 'Base', 'Estado', 'Acciones']}
        rows={(data[plans] || []).filter(p => !machine || p.maquinaId === machine)} empty="Sin planes para esta selección."
        row={p => <tr key={p.id}><td>{machines.get(p.maquinaId)?.nombre || p.maquinaId}</td><td>{p.actividades}</td>
          <td>{p.tipoVencimiento === 'FECHA' ? p.frecuenciaTiempo : p.contador + ' · ' + p.frecuenciaUso}</td>
          <td>{p.tipoVencimiento === 'FECHA' ? showDate(p.fechaBase) : p.lecturaBase}</td>
          <td><Badge tone={p.activo ? 'green' : 'neutral'}>{p.activo ? 'Activo' : 'Inactivo'}</Badge></td>
          <td><button onClick={() => setAction({ kind: 'plan', item: p })}>Editar</button>
            <button onClick={() => setAction({ kind: 'delete', item: p })}>Eliminar</button></td></tr>} />
    </Panel>
    <Panel title="Revisiones preventivas">
      <div className="filter-bar"><Select label="Estado" placeholder="Todos" value={status} onChange={e => setStatus(e.target.value)}
        options={['PENDIENTE', 'PROGRAMADA', 'COMPLETADA'].map(s => [s, stateLabel(s)])} /></div>
      <Table caption="Revisiones preventivas" rows={list} empty="No hay revisiones para estos filtros."
        headers={['Máquina y actividades', 'Vencimiento', 'Ventana', 'Estado', 'Resultado o acciones']}
        row={r => <tr key={r.id}><td><button className="text-button" onClick={() => showMachine(r.maquinaId)}>{r.maquinaNombre || r.maquinaCodigo}</button><p>{r.actividades}</p></td>
          <td>{r.vencimientoEn ? showDate(r.vencimientoEn) : r.lecturaObjetivo ?? r.claveVencimiento}</td>
          <td>{r.ventanaConfirmada ? showDate(r.inicioIndisponibilidad) + ' – ' + showDate(r.finIndisponibilidad) : 'Sin confirmar'}</td>
          <td><Badge state={r.estado} /></td><td>{r.estado === 'COMPLETADA' ? <>{r.resultado}<small>{showDate(r.completadaEn)}</small></> :
            <><button onClick={() => setAction({ kind: 'window', item: r })}>Programar ventana</button>
              <button onClick={() => setAction({ kind: 'complete', item: r })}>Completar revisión</button></>}</td></tr>} />
    </Panel>
    <WindowSearch key={version} />
    {action?.kind === 'plan' && <PlanForm machines={options} item={item} close={close} saved={saved} />}
    {action?.kind === 'delete' && <FormDialog title="Eliminar plan" close={close} onSaved={saved} submitLabel="Eliminar"
      onSave={() => write(plans + '/' + item.id, undefined, 'DELETE')}>
      <p>{item.actividades}</p><p>Solo se pueden eliminar planes sin revisiones. También puedes desactivarlos desde Editar.</p>
    </FormDialog>}
    {action?.kind === 'evaluate' && <FormDialog title="Evaluar vencimientos" close={close} onSaved={saved} submitLabel="Evaluar"
      onSave={() => post(reviews + '/evaluar' + (machine ? '?maquinaId=' + machine : ''), {})}>
      <p>Se generarán las revisiones vencidas de los planes activos de {machines.get(machine)?.nombre || 'todas las máquinas visibles'}.</p>
    </FormDialog>}
    {action?.kind === 'window' && <FormDialog title="Programar ventana" close={close} onSaved={saved}
      onSave={form => put(reviews + '/' + item.id + '/ventana', windowBody(form, item))}>
      <p>{item.maquinaNombre} · {item.actividades}</p><Dates item={item} />
      <p>Al guardar se comprobarán los conflictos con producción.</p>
    </FormDialog>}
    {action?.kind === 'complete' && <FormDialog title="Completar revisión" close={close} onSaved={saved}
      onSave={form => post(reviews + '/' + item.id + '/completar', { resultado: form.get('resultado'), intervencionId: form.get('intervencionId') || null })}>
      <p>{item.maquinaNombre} · {item.actividades}</p>
      <label>Resultado<textarea name="resultado" required /></label>
      <Select label="Intervención de la máquina" name="intervencionId" placeholder="Sin vincular"
        options={(data.intervenciones || []).filter(i => i.maquinaId === item.maquinaId).map(i => [i.id, stateLabel(i.estado) + ' · ' + i.id])} />
    </FormDialog>}
  </>;
}
