import { resources, useRequest } from './api.js';
import { byId, formatNumber, groupBy, ratio, showDate } from './metrics.js';
import { Badge, Empty, Heading, Notice, Panel, Progress, Query, Select } from './ui.jsx';

const loadScenarios = signal => resources(['evaluaciones-interrupcion', 'alternativas'],
  ['ordenes-produccion', 'paradas'], signal);

function readable(value) {
  if (value == null) return '—';
  if (Array.isArray(value)) return value.map(readable).join(', ') || '—';
  if (typeof value === 'object') return Object.entries(value)
    .map(([name, item]) => `${name.replaceAll('_', ' ')}: ${readable(item)}`).join(' · ') || '—';
  if (typeof value === 'boolean') return value ? 'Sí' : 'No';
  return String(value);
}

export function Scenarios({ id, navigate }) {
  const request = useRequest(loadScenarios);
  return <>
    <Heading title="Comparar alternativas" description="Estimaciones y recursos de las evaluaciones de interrupción registradas."
      action={<a className="button" href="/alternativas-operativas/index.html">Gestionar alternativas</a>} />
    <Query request={request}>{data => {
      const evaluations = [...data['evaluaciones-interrupcion']].sort((a, b) => Date.parse(b.evaluadaEn) - Date.parse(a.evaluadaEn));
      const orders = byId(data['ordenes-produccion']);
      const stops = byId(data.paradas);
      const selected = evaluations.find(item => item.id === id) || evaluations[0];
      if (!selected) return <Panel title="Evaluaciones de interrupción"><Empty>No hay evaluaciones registradas en tus áreas.</Empty></Panel>;
      const alternatives = groupBy(data.alternativas, 'evaluacionId').get(selected.id) || [];
      const decision = alternatives.find(item => item.id === selected.alternativaElegidaId);
      const order = orders.get(selected.ordenId);
      const stop = stops.get(selected.paradaId);
      const duration = item => {
        const hours = (Date.parse(item.finalizacionEstimada) - Date.parse(selected.evaluadaEn)) / 3600000;
        return Number.isFinite(hours) && hours >= 0 ? hours : null;
      };
      const longest = Math.max(0, ...alternatives.map(item => duration(item) ?? 0));
      return <>
        <div className="scenario-filter"><Select label="Evaluación" value={selected.id} onChange={event => navigate('escenarios', event.target.value)}
          options={evaluations.map(item => [item.id, `${orders.get(item.ordenId)?.codigo || 'Evaluación'} · ${showDate(item.evaluadaEn)}`])} /></div>
        <Notice tone="amber"><strong>{stop?.descripcion || 'Interrupción evaluada'}</strong>
          {order?.codigo && <> · <a href={`#produccion/${order.id}`}>{order.codigo}</a></>}
          {selected.cantidadPendiente != null && <> · Cantidad pendiente {formatNumber(selected.cantidadPendiente)}</>}</Notice>
        <Panel title="Tiempo estimado" meta={`Desde ${showDate(selected.evaluadaEn)}`}>
          {alternatives.length ? <div className="bar-list timed-bars">{alternatives.map(item => <div key={item.id}>
            <strong>{item.nombre || 'Alternativa'}</strong>
            <Progress value={duration(item) == null ? null : longest ? ratio(duration(item), longest) : 0}
              tone={decision?.id === item.id ? 'amber' : ''}
              annotation={`${item.nombre || 'Alternativa'} · ${formatNumber(duration(item))} horas estimadas`} />
            <span>{duration(item) == null ? 'Sin estimación' : `${formatNumber(duration(item))} h`}</span>
          </div>)}</div> : <Empty>No hay alternativas registradas para esta evaluación.</Empty>}
        </Panel>
        {alternatives.length > 0 && <Panel title="Criterios de comparación"><div className="table-wrap" role="region" aria-label="Comparación de alternativas" tabIndex={0}>
          <table className="comparison"><thead><tr><th scope="col">Criterio</th>{alternatives.map(item => <th scope="col" key={item.id}>{item.nombre || 'Alternativa'}</th>)}</tr></thead>
            <tbody>{[
              ['Descripción', 'descripcion'], ['Finalización estimada', 'finalizacionEstimada'], ['Retraso', 'retraso'],
              ['Recursos requeridos', 'recursosRequeridos'], ['Restricciones', 'restricciones'],
              ['Supuestos', 'supuestos'], ['Datos por verificar', 'datosNoVerificables'],
            ].map(([label, field]) => <tr key={field}><th scope="row">{label}</th>{alternatives.map(item =>
              <td key={item.id}>{field === 'finalizacionEstimada' ? showDate(item[field]) : readable(item[field])}</td>)}</tr>)}</tbody>
          </table>
        </div></Panel>}
        <Panel title="Decisión">
          {decision || selected.alternativaElegidaId ? <div className="decision">
            <Badge tone="green">{decision?.nombre || 'Alternativa seleccionada'}</Badge>
            <p>{selected.justificacion || 'Sin justificación registrada.'}</p>
            {selected.aprobadoEn && <small className="muted">Aprobada {showDate(selected.aprobadoEn)}</small>}
          </div> : <Empty>Sin decisión registrada.</Empty>}
        </Panel>
      </>;
    }}</Query>
  </>;
}
