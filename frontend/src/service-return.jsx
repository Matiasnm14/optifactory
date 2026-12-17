import { useCallback, useState } from 'react';
import { api, collection, post, useRequest } from './api.js';
import { showDate, stateLabel } from './metrics.js';
import { Badge, Empty, FormDialog, Panel, Query, Select, Table } from './ui.jsx';

const resource = 'retornos-servicio';
const evaluations = resource + '/evaluaciones';
const outcomes = ['CONFORME', 'NO_CONFORME', 'NO_APLICA'].map(s => [s, stateLabel(s)]);

export function approvalBlocks(detail, availability) {
  const reasons = [];
  if (!detail.sinCondicionesPendientes) reasons.push(detail.condicionesPendientes || 'Condiciones pendientes sin verificar.');
  if (!detail.verificaciones.length) reasons.push('No hay verificaciones registradas.');
  for (const check of detail.verificaciones) {
    if (check.resultado !== 'CONFORME' && !(check.resultado === 'NO_APLICA' && check.justificacion?.trim())) {
      reasons.push(check.descripcion + ' · ' + stateLabel(check.resultado));
    }
  }
  if (!availability) reasons.push('No se pudo verificar la disponibilidad.');
  if (availability?.motivo === 'SUSPENSION_SEGURIDAD') reasons.push('Existe una suspensión de seguridad.');
  return reasons;
}

function EvaluationForm({ job, close, saved }) {
  const [checks, setChecks] = useState([0]);
  const [conditions, setConditions] = useState('');
  const [uncertain, setUncertain] = useState(false);
  return <FormDialog title="Evaluar retorno" close={close} onSaved={saved} submitDisabled={uncertain}
    onSave={async form => {
      const body = { maquinaId: job.maquinaId, intervencionId: job.id, sinCondicionesPendientes: conditions === 'sin',
        condicionesPendientes: form.get('pendientes')?.trim() || null,
        verificaciones: checks.map(id => ({ descripcion: form.get('check' + id).trim(),
          resultado: form.get('result' + id), justificacion: form.get('reason' + id)?.trim() || null })) };
      try { return await post(evaluations, body); }
      catch (error) {
        if (!error.status || error.status >= 500) {
          setUncertain(true);
          throw new Error('No se confirmó el registro. Cierra y actualiza el historial antes de repetirlo.');
        }
        throw error;
      }
    }}>
    <p>El equipo quedará pendiente de autorización. La evaluación no reanuda las paradas.</p>
    {checks.map((id, index) => <Check key={id} id={id} number={index + 1}
      remove={checks.length > 1 && (() => setChecks(checks.filter(n => n !== id)))} />)}
    <button type="button" disabled={checks.length >= 100} onClick={() => setChecks([...checks, checks.at(-1) + 1])}>Agregar verificación</button>
    <Select label="Condiciones pendientes" required value={conditions} onChange={e => setConditions(e.target.value)}
      options={[['sin', 'Sin condiciones pendientes'], ['con', 'Quedan condiciones pendientes']]} />
    {conditions === 'con' && <label>Condiciones por resolver<textarea name="pendientes" required maxLength={4000} /></label>}
  </FormDialog>;
}

function Check({ id, number, remove }) {
  const [result, setResult] = useState('');
  return <fieldset><legend>Verificación {number}</legend>
    <label>Descripción<input required maxLength={2000} name={'check' + id} /></label>
    <Select label="Resultado" name={'result' + id} required value={result} onChange={e => setResult(e.target.value)} options={outcomes} />
    <label>Justificación {result === 'NO_APLICA' && '(obligatoria)'}<textarea name={'reason' + id} required={result === 'NO_APLICA'} maxLength={2000} /></label>
    {remove && <button type="button" onClick={remove}>Quitar verificación</button>}
  </fieldset>;
}

function Assessment({ id, latest, availability, authorized, saved }) {
  const detail = useRequest(useCallback(signal => api('/api/v1/' + evaluations + '/' + id, { signal }), [id]));
  const [decision, setDecision] = useState('');
  const approve = decision === 'APROBADA';
  return <Query request={detail}>{record => {
    const blockers = approvalBlocks(record, availability);
    return <Panel title="Verificaciones de retorno" meta={showDate(record.registradoEn)}>
      <Table caption="Verificaciones" rows={record.verificaciones} empty="Sin verificaciones."
        headers={['Descripción', 'Resultado', 'Justificación']} row={c => <tr key={c.id}>
          <td>{c.descripcion}</td><td><Badge state={c.resultado} /></td><td>{c.justificacion || '—'}</td></tr>} />
      {blockers.map((reason, index) => <p className="alert-item" key={index}>{reason}</p>)}
      {record.decision ? <p className="alert-item">{stateLabel(record.decision)} · {showDate(record.decididoEn)} · {record.responsableId} {record.motivo}</p>
        : !latest ? <p className="alert-item">Una evaluación posterior reemplazó esta solicitud.</p>
        : !authorized ? <p className="alert-item">Pendiente de decisión de la persona responsable de mantenimiento.</p>
        : <div className="filter-bar">
          <button className="primary" disabled={!!blockers.length} onClick={() => setDecision('APROBADA')}>Aprobar retorno</button>
          <button onClick={() => setDecision('RECHAZADA')}>Rechazar retorno</button>
        </div>}
      {decision && <FormDialog title={approve ? 'Aprobar retorno' : 'Rechazar retorno'} close={() => setDecision('')}
        submitLabel="Confirmar decisión" onSaved={saved} onSave={form => post(evaluations + '/' + id + '/decision', {
          decision, motivo: form.get('motivo').trim() || null, restriccionesRevisadas: form.has('revisadas'),
        })}>
        {approve && <label className="check"><input required name="revisadas" type="checkbox" /> Revisé las restricciones de la máquina y de su línea.</label>}
        <label>Motivo {approve && '(opcional)'}<textarea name="motivo" required={!approve} maxLength={4000} /></label>
      </FormDialog>}
    </Panel>;
  }}</Query>;
}

function JobReturn({ job, authorized, changed }) {
  const [open, setOpen] = useState(false);
  const [selected, setSelected] = useState(null);
  const load = useCallback(async signal => {
    const [availability, history, records] = await Promise.all([
      collection('maquinas/disponibilidad-retorno', signal),
      collection('maquinas/' + job.maquinaId + '/disponibilidad-retorno/historial', signal),
      collection(resource, signal),
    ]);
    const rows = records.filter(row => row.intervencionId === job.id);
    const registered = history.filter(h => h.evento === 'EVALUACION_REGISTRADA' && rows.some(r => r.id === h.evaluacionId));
    return { availability: availability.find(m => m.maquinaId === job.maquinaId), rows, registered };
  }, [job]);
  const request = useRequest(load);
  const saved = () => { setOpen(false); setSelected(null); request.refresh(); changed(); };
  return request.pending ? <p role="status">Consultando disponibilidad…</p> : <Query request={request}>{({ availability, rows, registered }) => {
    const latest = registered[0]?.evaluacionId;
    const current = selected || latest;
    return <>
      <Panel title="Disponibilidad de la máquina" meta={<Badge state={availability?.estado} />}>
        <div className="filter-bar"><p>{stateLabel(availability?.motivo)} · {showDate(availability?.ultimoRegistroEn)}</p>
          <button className="primary" onClick={() => setOpen(true)}>Evaluar retorno</button></div>
        <p className="alert-item">Resultado de la intervención · {job.resultado || 'Sin resultado'}</p>
        <Table caption="Historial de retorno" rows={rows} headers={['Registro', 'Decisión', 'Motivo', 'Controles']}
          empty="Sin evaluaciones para esta intervención." row={row => {
            const entry = registered.find(h => h.evaluacionId === row.id);
            return <tr key={row.id}><td>{showDate(entry?.ocurridoEn)} {row.id === latest && '· Última'}</td>
              <td>{row.decision ? stateLabel(row.decision) : 'Sin decisión'}</td><td>{row.motivo || '—'}</td>
              <td>{entry ? <button aria-pressed={current === row.id} onClick={() => setSelected(row.id)}>Ver controles</button>
                : row.verificaciones || 'Histórico'}</td></tr>;
          }} />
      </Panel>
      {current && <Assessment key={current} id={current} latest={current === latest} availability={availability}
        authorized={authorized} saved={saved} />}
      {open && <EvaluationForm job={job} close={() => setOpen(false)} saved={saved} />}
    </>;
  }}</Query>;
}

export function ServiceReturn({ data, session, refresh }) {
  const [selected, setSelected] = useState('');
  const jobs = (data.intervenciones || []).filter(i => i.estado === 'COMPLETADA');
  const job = jobs.find(i => i.id === selected);
  return <>
    <Panel title="Retorno a servicio" meta={<button onClick={refresh}>Actualizar</button>}>
      {jobs.length ? <div className="filter-bar">
        <Select label="Intervención completada" value={selected} onChange={e => setSelected(e.target.value)}
          options={jobs.map(i => [i.id, (data.maquinas?.find(m => m.id === i.maquinaId)?.nombre || i.maquinaId) + ' · ' + i.id])} />
      </div> : <Empty>No hay intervenciones completadas en tus áreas.</Empty>}
    </Panel>
    {job && <JobReturn key={job.id} job={job} authorized={session.roles.includes('RESPONSABLE_MANTENIMIENTO')} changed={refresh} />}
  </>;
}
