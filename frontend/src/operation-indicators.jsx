import { useCallback, useState } from 'react';
import { api, collection, useRequest } from './api.js';
import { readExact } from './order-corrections.jsx';
import { Heading, Panel, Query, Select } from './ui.jsx';

export function indicatorQuery(form) {
  const lineaId = form.get('lineaId'), inicio = form.get('desde'), fin = form.get('hasta');
  const desde = new Date(inicio), hasta = new Date(fin);
  if (!lineaId || !inicio || !fin || !Number.isFinite(desde.getTime()) || !Number.isFinite(hasta.getTime()) || desde >= hasta) throw new Error('Seleccioná una línea y un período válido.');
  return { lineaId, desde: desde.toISOString(), hasta: hasta.toISOString() };
}

export function Metric({ title, metric }) {
  if (!metric) return <div><strong>{title}:</strong> Sin datos</div>;
  const coverage = { COMPLETA: 'Completa', PARCIAL: 'Parcial', SIN_DATOS: 'Sin datos' }[metric.cobertura] || metric.cobertura;
  return <div><strong>{title}:</strong> {metric.valor == null ? 'Sin dato' : `${metric.valor} ${metric.unidad || ''}`} · {coverage}
    {metric.motivos?.length > 0 && <small className="block">{metric.motivos.map(m => m.replaceAll('_', ' ').toLowerCase()).join(' · ')}</small>}
    {metric.definicion && <small className="block">{metric.definicion}</small>}
  </div>;
}

export function OperationIndicators({ session }) {
  if (!session?.roles.some(r => ['SUPERVISION_PRODUCCION', 'AUDITORIA'].includes(r))) return <p>Tu cuenta no tiene acceso a indicadores.</p>;
  return <IndicatorsPage />;
}

function IndicatorsPage() {
  const lines = useRequest(useCallback(async signal => {
    try { return { items: await collection('lineas', signal) }; }
    catch (error) { if (error.status === 403) return { items: null }; throw error; }
  }, []));
  const [params, setParams] = useState(null), [error, setError] = useState(null);
  return <><Heading title="Indicadores de operación" description="Producción y paradas por línea y período." />
    <Query request={lines}>{({ items: rows }) => <Panel title="Consultar indicadores"><form onSubmit={e => {
      e.preventDefault(); try { setParams(indicatorQuery(new FormData(e.currentTarget))); setError(null); } catch (problem) { setError(problem.message); setParams(null); }
    }}>
      {rows ? <Select label="Línea" name="lineaId" required options={rows.map(l => [l.id, l.nombre || l.id])} /> :
        <label>Identificador de línea<input name="lineaId" required placeholder="UUID de la línea" /><small>Tu rol puede consultar indicadores, pero no el listado de líneas. Solicitá el identificador de una línea de tu área.</small></label>}
      <label>Desde <input type="datetime-local" name="desde" required /></label>
      <label>Hasta <input type="datetime-local" name="hasta" required /></label>
      <small>Ingresá las fechas en la zona horaria de tu dispositivo. El resultado muestra la zona de la planta.</small>
      <button>Consultar</button>{error && <p role="alert">{error}</p>}
    </form></Panel>}</Query>
    {params && <IndicatorResults key={JSON.stringify(params)} params={params} />}
  </>;
}

function IndicatorResults({ params }) {
  const load = useCallback(signal => api(`/api/v1/indicadores-operacion?${new URLSearchParams(params)}`, { signal }, readExact), [params]);
  const request = useRequest(load);
  return <Query request={request}>{data => <>
    <Panel title="Período consultado"><p>Desde {data.desde} hasta {data.hasta} · Corte {data.corte} · Zona de planta {data.zonaHoraria}</p></Panel>
    <Panel title="Producción">{!data.produccion?.length && <p>Sin grupos de producción para el período.</p>}
      {data.produccion?.map((p, i) => <section key={`${p.productoId}-${p.unidad}-${i}`}><h3>Producto {p.productoId || 'Sin identificar'} · {p.unidad || 'Unidad no verificada'}</h3>
        <Metric title="Planificada" metric={p.planificada} /><Metric title="Aceptada" metric={p.real} /><Metric title="Cumplimiento" metric={p.cumplimiento} />
        <p>Órdenes {p.conteos?.ordenes ?? 'Sin dato'} · Reportes finales {p.conteos?.reporteFinal ?? 'Sin dato'} · Parciales {p.conteos?.reporteParcial ?? 'Sin dato'} · Ausentes {p.conteos?.reporteAusente ?? 'Sin dato'}</p>
      </section>)}
    </Panel>
    <Panel title="Paradas"><Metric title="Duración total" metric={data.paradas?.total} />
      {data.paradas?.porCausa?.map((c, i) => <Metric key={c.causaId || i} title={c.causa || 'Sin clasificar'} metric={c.duracion} />)}
    </Panel>
  </>}</Query>;
}
