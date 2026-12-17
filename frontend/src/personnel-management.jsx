import { useEffect, useState } from 'react';
import { api, post, put } from './api.js';
import { showDate } from './metrics.js';
import { FormDialog, Panel, Select, Table } from './ui.jsx';

const options = items => (items || []).map(item => [item.id, [item.identificacion || item.codigo, item.nombre].filter(Boolean).join(' · ') || item.id]);
const local = value => {
  if (!value) return '';
  const d = new Date(value), pad = n => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
};
const instant = (value, original) => original && value === local(original) ? original : new Date(value).toISOString();
function useSafeCreate() {
  const [uncertain, setUncertain] = useState(false);
  const run = async action => {
    try { return await action(); }
    catch (error) { if (!error.status || error.status >= 500 || error.status === 401) setUncertain(true); throw error; }
  };
  return { uncertain, run };
}
const Uncertain = () => <p>El resultado es incierto. Cerrá esta ventana y revisá los registros antes de volver a intentar.</p>;
function interval(form, original) {
  const inicio = instant(form.get('inicio'), original?.inicio), fin = instant(form.get('fin'), original?.fin);
  if (Date.parse(fin) <= Date.parse(inicio)) throw new Error('El fin debe ser posterior al inicio. Para un turno nocturno, elegí el día siguiente.');
  return { inicio, fin };
}
function Dates({ item }) {
  return <><label>Inicio<input name="inicio" type="datetime-local" required defaultValue={local(item?.inicio)} /></label>
    <label>Fin<input name="fin" type="datetime-local" required defaultValue={local(item?.fin)} /></label>
    <small>Para un turno nocturno, seleccioná como fin el día siguiente.</small></>;
}
function PersonForm({ item, areas, close, saved }) {
  const safe = useSafeCreate();
  return <FormDialog title={item ? 'Editar persona' : 'Registrar persona'} close={() => close(safe.uncertain)} onSaved={saved} submitDisabled={safe.uncertain} onSave={form => {
    const body = { identificacion: form.get('identificacion').trim(), nombre: form.get('nombre').trim(),
      areaId: form.get('areaId'), usuarioId: item?.usuarioId || null, activo: form.get('activo') === 'true' };
    if (!body.nombre || !body.identificacion) throw new Error('Ingresá nombre e identificación.');
    return item ? put(`personas/${item.id}`, body) : safe.run(() => post('personas', body));
  }}>
    {safe.uncertain && <Uncertain />}
    <label>Identificación<input name="identificacion" required defaultValue={item?.identificacion || ''} /></label>
    <label>Nombre<input name="nombre" required defaultValue={item?.nombre || ''} /></label>
    <Select label="Área" name="areaId" required defaultValue={item?.areaId || ''} options={options(areas)} />
    <Select label="Estado" name="activo" required defaultValue={item?.activo === false ? 'false' : 'true'} options={[["true", 'Activa'], ['false', 'Inactiva']]} />
  </FormDialog>;
}
function PeriodForm({ person, item, shifts, close, saved }) {
  const [type, setType] = useState(item?.tipo || '');
  const safe = useSafeCreate();
  return <FormDialog title={item ? 'Editar período' : 'Registrar período'} close={() => close(safe.uncertain)} onSaved={saved} submitDisabled={safe.uncertain} onSave={form => {
    const body = { personaId: person.id, tipo: type, turnoId: type === 'TURNO' ? form.get('turnoId') : null,
      motivo: form.get('motivo').trim() || null, ...interval(form, item) };
    return item ? put(`periodos-personal/${item.id}`, body) : safe.run(() => post('periodos-personal', body));
  }}>
    {safe.uncertain && <Uncertain />}
    <Select label="Tipo" required value={type} onChange={e => setType(e.target.value)} options={[["TURNO", 'Turno'], ['DISPONIBILIDAD', 'Disponibilidad'], ['AUSENCIA', 'Ausencia']]} />
    {type === 'TURNO' && <Select label="Turno" name="turnoId" required defaultValue={item?.turnoId || ''} options={options(shifts)} />}
    <Dates item={item} /><label>Motivo<input name="motivo" defaultValue={item?.motivo || ''} /></label>
  </FormDialog>;
}
function TrainingForm({ person, item, training, close, saved }) {
  const safe = useSafeCreate();
  return <FormDialog title={item ? 'Editar capacitación' : 'Registrar capacitación'} close={() => close(safe.uncertain)} onSaved={saved} submitDisabled={safe.uncertain} onSave={form => {
    const obtenidaEn = form.get('obtenidaEn'), venceEn = form.get('venceEn') || null;
    if (venceEn && venceEn < obtenidaEn) throw new Error('El vencimiento no puede ser anterior a la obtención.');
    const body = { personaId: person.id, capacitacionId: form.get('capacitacionId'), obtenidaEn, venceEn };
    return item ? put(`persona-capacitaciones/${item.id}`, body) : safe.run(() => post('persona-capacitaciones', body));
  }}>
    {safe.uncertain && <Uncertain />}
    <Select label="Capacitación" name="capacitacionId" required defaultValue={item?.capacitacionId || ''} options={options(training)} />
    <label>Fecha de obtención<input name="obtenidaEn" type="date" required defaultValue={item?.obtenidaEn || ''} /></label>
    <label>Vencimiento (opcional)<input name="venceEn" type="date" defaultValue={item?.venceEn || ''} /></label>
  </FormDialog>;
}
function EvaluateAssignment({ person, lines, close, evaluated }) {
  return <FormDialog title="Evaluar asignación" close={close} onSaved={evaluated} submitLabel="Evaluar conflictos" onSave={async form => {
    const body = { personaId: person.id, lineaId: form.get('lineaId') || null,
      operacionOrdenId: form.get('operacionOrdenId').trim() || null, ...interval(form) };
    if (!body.lineaId && !body.operacionOrdenId) throw new Error('Seleccioná una línea o ingresá una operación de orden.');
    return { body, evaluation: await post('asignaciones-personal/conflictos', body) };
  }}>
    <p>{person.nombre} · {person.identificacion}</p>
    <Select label="Línea" name="lineaId" placeholder="Sin línea" options={options(lines)} />
    <label>ID de operación de orden (opcional)<input name="operacionOrdenId" /></label><Dates />
  </FormDialog>;
}
function AvailabilityForm({ person, close, reviewed }) {
  return <FormDialog title="Consultar disponibilidad" close={close} onSaved={reviewed} submitLabel="Consultar" onSave={form => {
    const range = interval(form);
    return api(`/api/v1/personas/${person.id}/disponibilidad?` + new URLSearchParams({ desde: range.inicio, hasta: range.fin }));
  }}><p>{person.nombre} · {person.identificacion}</p><Dates /></FormDialog>;
}
function ConfirmAssignment({ proposal, close, saved }) {
  const [uncertain, setUncertain] = useState(false);
  return <FormDialog title="Confirmar asignación" close={() => close(uncertain)} onSaved={saved} submitDisabled={!proposal.evaluation.puedeGuardar || uncertain}
    submitLabel="Asignar" onSave={async () => {
      try { return await post('asignaciones-personal', proposal.body); }
      catch (error) { if (!error.status || error.status >= 500 || error.status === 401) setUncertain(true); throw error; }
    }}>
    <p>La disponibilidad se volverá a comprobar al guardar.</p>
    {(proposal.evaluation.bloqueos || []).map((item, i) => <p key={`b${i}`}>Bloqueo: {item.detalle || item.codigo}</p>)}
    {(proposal.evaluation.advertencias || []).map((item, i) => <p key={`a${i}`}>Aviso: {item.detalle || item.codigo}</p>)}
    {uncertain && <p>El resultado es incierto. Cerrá esta ventana y revisá las asignaciones antes de volver a intentar.</p>}
  </FormDialog>;
}

export function PersonnelManagement({ data, session, refresh }) {
  const canManage = session?.roles.includes('PERSONAL'), canAssign = session?.roles.includes('SUPERVISION_PRODUCCION');
  const [search, setSearch] = useState(''), [page, setPage] = useState(0), [selected, setSelected] = useState(null);
  const [status, setStatus] = useState(''), [area, setArea] = useState('');
  const [dialog, setDialog] = useState(null), [editing, setEditing] = useState(null), [proposal, setProposal] = useState(null);
  const [availability, setAvailability] = useState(null);
  const [assignmentWarnings, setAssignmentWarnings] = useState(null);
  const [reconciling, setReconciling] = useState(false);
  useEffect(() => { setReconciling(false); }, [data]);
  if (!canManage && !canAssign) return null;
  if (!data.personas) return <Panel title="Gestión de personal"><p>No tenés acceso al listado de personas.</p></Panel>;
  if (reconciling) return <Panel title="Gestión de personal"><p role="status">Actualizando registros para comprobar el resultado…</p></Panel>;
  const rows = data.personas.filter(p => `${p.nombre} ${p.identificacion}`.toLocaleLowerCase().includes(search.trim().toLocaleLowerCase())
    && (!status || String(p.activo) === status) && (!area || p.areaId === area));
  const person = data.personas.find(p => p.id === selected?.id);
  const close = () => { setDialog(null); setEditing(null); };
  const closeWrite = uncertain => { close(); if (uncertain) { setAvailability(null); setAssignmentWarnings(null); setReconciling(true); refresh(); } };
  const saved = result => { close(); setAvailability(null); setProposal(null); setAssignmentWarnings(result?.advertencias || null); refresh(); };
  return <Panel title="Gestión de personal">
    {canManage && <button onClick={() => { setEditing(null); setDialog('person'); }}>Registrar persona</button>}
    <label>Buscar por nombre o identificación<input value={search} onChange={e => { setSearch(e.target.value); setPage(0); }} /></label>
    <Select label="Estado" value={status} placeholder="Todos" onChange={e => { setStatus(e.target.value); setPage(0); }}
      options={[["true", 'Activas'], ['false', 'Inactivas']]} />
    <Select label="Área" value={area} placeholder="Todas las áreas" onChange={e => { setArea(e.target.value); setPage(0); }} options={options(data.areas)} />
    <Table caption="Personas" headers={['Identificación', 'Nombre', 'Estado', 'Acción']} rows={rows.slice(page * 20, page * 20 + 20)}
      empty="No hay personas que coincidan." row={p => <tr key={p.id}><td>{p.identificacion}</td><td>{p.nombre}</td>
        <td>{p.activo ? 'Activa' : 'Inactiva'}</td><td><button onClick={() => { setSelected(p); setAssignmentWarnings(null); }}>Ver ficha</button></td></tr>} />
    <nav aria-label="Páginas de personas"><button disabled={!page} onClick={() => setPage(page - 1)}>Anterior</button>
      <span> Página {page + 1} de {Math.max(1, Math.ceil(rows.length / 20))} </span>
      <button disabled={(page + 1) * 20 >= rows.length} onClick={() => setPage(page + 1)}>Siguiente</button></nav>
    {person && <section><h3>{person.nombre} · {person.identificacion}</h3>
      {canManage && <><button onClick={() => { setEditing(person); setDialog('person'); }}>Editar persona</button>
        <button onClick={() => { setEditing(null); setDialog('period'); }}>Registrar período</button>
        <button onClick={() => { setEditing(null); setDialog('training'); }}>Registrar capacitación</button></>}
      {canAssign && <button onClick={() => setDialog('assign')}>Evaluar asignación</button>}
      <button onClick={() => { setAvailability(null); setDialog('availability'); }}>Consultar disponibilidad</button>
      {assignmentWarnings && <div role="status"><p>Asignación registrada.</p>{assignmentWarnings.map((item, i) => <p key={i}>Aviso: {item.detalle || item.codigo}</p>)}</div>}
      {availability && availability.persona?.id === person.id && <section><h4>Disponibilidad consultada</h4>
        <p>{showDate(availability.desde)} — {showDate(availability.hasta)} · Zona {availability.zonaHoraria}</p>
        <p>Períodos registrados: {availability.periodos?.length ?? 'Sin datos'} · Asignaciones: {availability.asignaciones?.length ?? 'Sin datos'}</p>
        {(availability.periodos || []).map(p => <p key={p.id}>{p.tipo} · {showDate(p.inicio)} — {showDate(p.fin)} {p.turno?.nombre && `· ${p.turno.nombre}`}</p>)}
        {(availability.asignaciones || []).map(a => <p key={a.id}>Asignación · {showDate(a.inicio)} — {showDate(a.fin)}</p>)}
        {(availability.capacitaciones || []).map(t => <p key={t.id}>{t.nombre || t.codigo} · {t.estado}</p>)}
      </section>}
      <h4>Períodos</h4>
      {data['periodos-personal'] ? (data['periodos-personal'].filter(p => p.personaId === person.id).map(p => <p key={p.id}>
        {p.tipo} · {showDate(p.inicio)} — {showDate(p.fin)} · {p.motivo || 'Sin motivo'} {canManage && <button onClick={() => { setEditing(p); setDialog('period'); }}>Editar</button>}</p>)) : <p>Períodos no disponibles.</p>}
      <h4>Capacitaciones</h4>
      {data['persona-capacitaciones'] ? data['persona-capacitaciones'].filter(t => t.personaId === person.id).map(t => <p key={t.id}>
        {data.capacitaciones?.find(c => c.id === t.capacitacionId)?.nombre || t.capacitacionId} · Obtenida {t.obtenidaEn} · Vence {t.venceEn || 'Sin vencimiento'}
        {canManage && <button onClick={() => { setEditing(t); setDialog('training'); }}>Editar</button>}</p>) : <p>Capacitaciones no disponibles.</p>}
      <h4>Asignaciones</h4>
      {data['asignaciones-personal'] ? data['asignaciones-personal'].filter(a => a.personaId === person.id).map(a => <p key={a.id}>
        {data.lineas?.find(l => l.id === a.lineaId)?.nombre || a.lineaId || 'Sin línea'} · {showDate(a.inicio)} — {showDate(a.fin)}</p>) : <p>Asignaciones no disponibles.</p>}
    </section>}
    {dialog === 'person' && <PersonForm item={editing} areas={data.areas || []} close={closeWrite} saved={saved} />}
    {dialog === 'period' && person && <PeriodForm person={person} item={editing} shifts={data.turnos || []} close={closeWrite} saved={saved} />}
    {dialog === 'training' && person && <TrainingForm person={person} item={editing} training={data.capacitaciones || []} close={closeWrite} saved={saved} />}
    {dialog === 'assign' && person && <EvaluateAssignment person={person} lines={data.lineas || []} close={close}
      evaluated={result => { setProposal(result); setDialog('confirm'); }} />}
    {dialog === 'availability' && person && <AvailabilityForm person={person} close={close}
      reviewed={result => { setAvailability(result); close(); }} />}
    {dialog === 'confirm' && proposal && <ConfirmAssignment proposal={proposal} close={closeWrite} saved={saved} />}
  </Panel>;
}
