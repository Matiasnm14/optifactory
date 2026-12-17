import { useState } from 'react';
import { post, resources, useRequest } from './api.js';
import { byId, groupBy, shortDate, showDate } from './metrics.js';
import { Badge, Empty, FormDialog, Heading, Icon, Panel, Query, Select, Table } from './ui.jsx';
import { Maintenance } from './maintenance.jsx';
import { Preventive, readCounters } from './preventive.jsx';
import { ServiceReturn } from './service-return.jsx';

const loadEquipment = signal => resources([],
  ['maquinas', 'lineas', 'paradas', 'causas-parada', 'planes-preventivos', 'revisiones-preventivas',
    'intervenciones', 'estimaciones-reparacion', 'intervenciones/previsiones-reparacion', 'historial-estados-operativos'], signal,
  { 'planes-preventivos': readCounters, 'revisiones-preventivas': readCounters });

function ReportFailure({ machine, causes, session, saved, close }) {
  return <FormDialog title="Registrar avería" close={close} onSaved={saved} submitLabel="Registrar avería"
    onSave={form => post('paradas', {
      maquinaId: machine.id, lineaId: machine.lineaId, causaId: form.get('cause') || null,
      inicio: new Date().toISOString(), descripcion: form.get('description').trim(), creadoPor: session.usuarioId,
    })}>
    <p><strong>{machine.nombre || machine.codigo}</strong></p>
    <Select name="cause" label="Causa" options={causes.filter(item => item.activo !== false).map(item => [item.id, item.nombre || item.codigo])}
      placeholder="Sin causa confirmada" />
    <label>Descripción<textarea name="description" required rows={4} onChange={event =>
      event.target.setCustomValidity(event.target.value.trim() ? '' : 'Describe la avería.')} /></label>
  </FormDialog>;
}

function Timeline({ scheduled, navigate }) {
  if (!scheduled.length) return <Empty>No hay mantenimientos próximos con fecha de inicio.</Empty>;
  const today = Date.now();
  const end = Math.max(scheduled.at(-1).time, today + 86400000);
  const points = scheduled.slice(0, 8);
  return <div className="timeline-scroll">
    <ol className="timeline"><li><strong>Hoy</strong><i /><small>{shortDate.format(today)}</small></li>
      {points.map(({ key, machine, time }, index) => <li key={key}
        style={{ marginInlineStart: `${Math.min(18, (time - (points[index - 1]?.time ?? today)) / (end - today) * 26)}%` }}>
        <button className="text-button" onClick={() => navigate('equipos', machine.id)}>{machine.codigo || machine.nombre}</button>
        <i /><small>{shortDate.format(time)}</small>
      </li>)}</ol>
  </div>;
}

export function Equipment({ id, session, navigate }) {
  const request = useRequest(loadEquipment);
  const [tab, setTab] = useState('machines');
  const maintain = session?.roles.some(r => ['MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO'].includes(r));
  const [report, setReport] = useState(null);
  const [message, setMessage] = useState('');
  return <>
    <Heading title="Máquinas y mantenimiento" description="Estado de los equipos, averías y mantenimiento programado."
      action={session?.roles.some(r => ['MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO'].includes(r)) &&
        <a className="button" href="/integracion/">Integración simulada <Icon name="arrow" /></a>} />
    {message && <p className="success" role="status">{message}</p>}
    <Query request={request}>{data => {
      const machines = byId(data.maquinas || []);
      const lines = byId(data.lineas);
      const plans = byId(data['planes-preventivos']);
      const selected = id ? machines.get(id) : data.maquinas?.[0];
      const causes = byId(data['causas-parada']);
      const open = groupBy(data.paradas?.filter(stop => !stop.fin).sort((a, b) => Date.parse(b.inicio) - Date.parse(a.inicio)), 'maquinaId');
      const snapshots = groupBy(data['historial-estados-operativos']?.filter(row => row.maquinaId).sort((a, b) =>
        Date.parse(b.origenEn || b.recibidoEn) - Date.parse(a.origenEn || a.recibidoEn)), 'maquinaId');
      const interventions = groupBy(data.intervenciones, 'maquinaId');
      const currentState = machine => machine.activo === false ? 'INACTIVA'
        : open.has(machine.id) ? 'DETENIDA' : snapshots.get(machine.id)?.[0]?.estado || 'SIN_DATOS';
      const reviewRows = (data['revisiones-preventivas'] ?? []).map(item => ({
        ...item, machine: machines.get(item.maquinaId ?? plans.get(item.planId)?.maquinaId),
        time: Date.parse(item.inicioIndisponibilidad),
      }));
      const scheduled = reviewRows.filter(item => item.machine && item.time >= Date.now())
        .sort((a, b) => a.time - b.time).map(item => ({ ...item, key: item.id }));
      const scheduleByMachine = groupBy(scheduled.map(item => ({ ...item, maquinaId: item.machine.id })), 'maquinaId');
      const stop = open.get(selected?.id)?.[0];
      const interventionIds = new Set((interventions.get(selected?.id) || []).map(item => item.id));
      const estimate = (data['estimaciones-reparacion'] ?? []).filter(item => interventionIds.has(item.intervencionId))
        .sort((a, b) => Date.parse(b.registradaEn) - Date.parse(a.registradaEn))[0];
      const forecast = (data['intervenciones/previsiones-reparacion'] ?? []).find(item => item.maquinaId === selected?.id);
      return <>
        <div className="view-tabs" aria-label="Vistas de equipos">
          <button aria-pressed={tab === 'machines'} onClick={() => setTab('machines')}>Máquinas <span>{machines.size}</span></button>
          {(maintain || session?.roles.includes('SUPERVISION_PRODUCCION')) &&
            <button aria-pressed={tab === 'plan'} onClick={() => setTab('plan')}>Plan de mantenimiento</button>}
          {maintain && <button aria-pressed={tab === 'return'} onClick={() => setTab('return')}>Retorno a servicio</button>}
        </div>
        {id && !selected && <Empty>Este equipo no está disponible en tus áreas.</Empty>}
        {!data.maquinas && <p>No tienes acceso al catálogo de máquinas. Para solicitar mantenimiento, usa el identificador de la máquina.</p>}
        {tab === 'machines' && <div className="dashboard-grid equipment-grid">
          <div className="stack">
            <Panel><Table caption="Máquinas" rows={data.maquinas || []} empty={data.maquinas ? 'No hay máquinas en tus áreas.' : 'Catálogo de máquinas no disponible.'}
              headers={['ID', 'Máquina', 'Estado', 'Próximo mantenimiento']} row={machine => <tr key={machine.id}
                className={machine.id === selected?.id ? 'selected-row' : ''}>
                <td className="code">{machine.codigo || '—'}</td>
                <td><a href={`#equipos/${machine.id}`} aria-current={machine.id === selected?.id ? 'true' : undefined}>
                  {machine.nombre || 'Máquina sin nombre'}</a></td>
                <td><Badge state={currentState(machine)} /></td>
                <td>{scheduleByMachine.get(machine.id)?.[0]
                  ? showDate(scheduleByMachine.get(machine.id)[0].time) : 'Sin fecha'}</td>
              </tr>} /></Panel>
            <Panel title="Próximos mantenimientos"><Timeline scheduled={scheduled} navigate={navigate} /></Panel>
          </div>
          {selected && <Panel className="equipment-detail">
            <div className="equipment-title"><div><h2>{selected.codigo || selected.nombre || 'Equipo'}</h2>
              {selected.codigo && <p className="muted">{selected.nombre}</p>}</div><Badge state={currentState(selected)} /></div>
            <dl className="facts">
              <div><dt>Línea</dt><dd>{lines.get(selected.lineaId)?.nombre || 'Sin línea disponible'}</dd></div>
              <div><dt>Ubicación</dt><dd>{selected.ubicacion || 'Sin registro'}</dd></div>
              <div><dt>Avería abierta</dt><dd>{stop?.descripcion || causes.get(stop?.causaId)?.nombre || 'Sin registro'}</dd></div>
              <div><dt>Fin estimado de reparación</dt><dd>{showDate(forecast?.finalizacionPrevista || estimate?.finalizacionEstimada)}</dd></div>
            </dl>
            {selected.activo !== false && session?.roles.includes('SUPERVISION_PRODUCCION') &&
              <button className="primary" onClick={() => { setReport(selected); setMessage(''); }}>Registrar avería</button>}
          </Panel>}
        </div>}
        {tab === 'plan' && <Preventive data={data} maintain={maintain} refresh={request.refresh}
          showMachine={machineId => { navigate('equipos', machineId); setTab('machines'); }} />}
        {tab === 'return' && maintain && <ServiceReturn data={data} session={session} refresh={request.refresh} />}
        {tab === 'machines' && <Maintenance machine={selected} stops={data.paradas} session={session} onChanged={request.refresh} />}
        {report && <ReportFailure machine={report} causes={[...causes.values()]} session={session} close={() => setReport(null)}
          saved={() => { setReport(null); setMessage('Avería registrada.'); request.refresh(); }} />}
      </>;
    }}</Query>
  </>;
}
