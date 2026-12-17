import { Traceability } from './traceability.jsx';
import { resources, useRequest } from './api.js';
import { amount, byId, formatNumber, formatPercent, groupBy, lotLabel, ratio, showDate } from './metrics.js';
import { Badge, Empty, Heading, Panel, Progress, Query, Table } from './ui.jsx';
import { PersonnelManagement } from './personnel-management.jsx';

const loadPeople = signal => resources([], ['personas', 'asignaciones-personal', 'periodos-personal', 'turnos',
  'persona-capacitaciones', 'capacitaciones', 'lineas', 'inspecciones', 'resultados-inspeccion',
  'controles-calidad', 'areas'], signal);
const current = (item, now) => item.inicio && Date.parse(item.inicio) <= now &&
  (!item.fin || Date.parse(item.fin) > now);

function Quality({ data, id, navigate }) {
  const controls = byId(data['controles-calidad']);
  const results = groupBy(data['resultados-inspeccion'], 'inspeccionId');
  const inspections = [...(data.inspecciones ?? [])].sort((a, b) => Date.parse(b.realizadaEn) - Date.parse(a.realizadaEn));
  return <Panel title={id ? "Controles directos del lote" : "Inspecciones de calidad"} meta={!id && data.inspecciones && formatNumber(inspections.length)}>
    {!id && !inspections.length && <Empty>{data.inspecciones ? 'No hay inspecciones registradas.' : 'Tu cuenta no tiene acceso a las inspecciones.'}</Empty>}
    {id && <div className="alert-item"><button onClick={() => navigate('personal')}>Ver todos los lotes</button></div>}
    {id && !inspections.some(item => item.loteId === id) && <Empty>Aquí solo se detallan controles registrados directamente en el lote. Las inspecciones de su orden se muestran en Trazabilidad.</Empty>}
    {inspections.filter(item => !id || item.loteId === id).map(inspection => <article className="quality-record" key={inspection.id}>
      <div className="split"><h3>{inspection.loteId
        ? lotLabel({ codigo: inspection.codigoLote, id: inspection.loteId }) : 'Inspección de orden'}</h3>
        <Badge state={inspection.estado} tone={['ACEPTADA', 'CONFORME', 'APROBADA'].includes(inspection.estado)
          ? 'green' : ['RECHAZADA', 'RETENIDA', 'NO_CONFORME'].includes(inspection.estado) ? 'red' : 'neutral'} /></div>
      <p className="muted">{showDate(inspection.realizadaEn)}</p>
      {(results.get(inspection.id) ?? []).map(item => {
        const control = controls.get(item.controlId);
        const value = typeof item.valor === 'number' ? amount(item.valor) : null;
        const limit = typeof item.criterioAplicado?.max === 'number' ? item.criterioAplicado.max : null;
        return <div key={item.id} className="quality-value">
          <div className="split"><strong>{control?.nombre || 'Resultado de control'}</strong><span>{
            value != null ? `${formatNumber(value)} ${control?.unidad || ''}` : typeof item.valor === 'string' ? item.valor : item.resultado || '—'}</span></div>
          {value != null && limit > 0 && value >= 0 && <>
            <Progress value={ratio(value, Math.max(limit, value) * 1.15)}
              annotation={`${control?.nombre || 'Valor observado'} · ${formatNumber(value)} ${control?.unidad || ''}`}
              tone={value > limit ? 'red' : 'green'} />
            <small className="muted">Límite aplicado ≤ {formatNumber(limit)} {control?.unidad}</small>
          </>}
        </div>;
      })}
    </article>)}
  </Panel>;
}

export function People({ id, navigate, session }) {
  const request = useRequest(loadPeople);
  return <>
    <Heading title="Personal y calidad" description="Asignaciones vigentes, disponibilidad e inspecciones por lote."
      action={session?.roles.includes('CALIDAD') && <a className="button" href="#calidad/inspecciones">Gestionar inspecciones</a>} />
    <Query request={request}>{data => {
      const now = Date.now();
      const today = new Date().toLocaleDateString('sv-SE');
      const people = byId(data.personas);
      const lines = byId(data.lineas);
      const shifts = byId(data.turnos);
      const training = byId(data.capacitaciones);
      const qualifications = groupBy(data['persona-capacitaciones']?.filter(item =>
        (!item.venceEn || item.venceEn >= today) && (!item.obtenidaEn || item.obtenidaEn <= today)), 'personaId');
      const periods = groupBy(data['periodos-personal']?.filter(item => current(item, now)), 'personaId');
      const assignments = groupBy(data['asignaciones-personal']?.filter(item => current(item, now)), 'lineaId');
      return <>
        <PersonnelManagement data={data} session={session} refresh={request.refresh} />
        {session?.roles.includes('CALIDAD') &&
          <Traceability id={id} navigate={navigate} />}
        <div className="dashboard-grid people-grid">
        <div className="stack">
          {!assignments.size && <Panel title="Asignaciones vigentes"><Empty>{data['asignaciones-personal']
            ? 'No hay asignaciones vigentes en tus áreas.' : 'Tu cuenta no tiene acceso a las asignaciones.'}</Empty></Panel>}
          {[...assignments].map(([lineId, assigned]) => {
            const rows = [...new Set(assigned.map(item => item.personaId))].map(personId => {
              const person = people.get(personId);
              const active = periods.get(personId) ?? [];
              const shift = shifts.get(active.find(item => item.turnoId)?.turnoId);
              const state = person?.activo === false || active.some(item => item.tipo === 'AUSENCIA') ? 'NO_DISPONIBLE'
                : active.some(item => item.tipo === 'DISPONIBILIDAD' || item.tipo === 'TURNO') ? 'DISPONIBLE' : 'SIN_DATOS';
              return { personId, person, shift, state };
            });
            const known = rows.filter(item => item.state !== 'SIN_DATOS');
            const availability = ratio(known.filter(item => item.state === 'DISPONIBLE').length, known.length);
            return <Panel key={lineId ?? 'sin-linea'} title={lines.get(lineId)?.nombre || 'Línea sin identificar'}
              meta={availability == null ? 'Sin disponibilidad registrada'
                : `Disponibilidad ${formatPercent(availability)} · ${known.length} de ${rows.length} con dato`}>
              <Table caption={`Asignaciones de ${lines.get(lineId)?.nombre || 'línea'}`} headers={['ID', 'Nombre', 'Turno', 'Capacitaciones', 'Estado']}
                rows={rows} row={({ personId, person, shift, state }) => <tr key={personId}>
                  <td className="code">{person?.identificacion || '—'}</td><td><strong>{person?.nombre || 'Persona sin nombre visible'}</strong></td>
                  <td>{shift?.nombre || '—'}</td><td>{(qualifications.get(personId) ?? []).map(item => {
                    const qualification = training.get(item.capacitacionId);
                    return qualification && <span className="qualification" title={qualification.nombre} key={item.id}>{qualification.codigo || qualification.nombre}</span>;
                  })}</td><td><Badge state={state} /></td>
                </tr>} />
            </Panel>;
          })}
        </div>
        <Quality data={data} id={id} navigate={navigate} />
        </div>
      </>;
    }}</Query>
  </>;
}
