import { useCallback, useState } from 'react';
import { resources, useRequest } from './api.js';
import { Empty, Heading, Icon, Query } from './ui.jsx';
import { Controls, Inspections, Results } from './quality-inspections.jsx';
import { Blocks, Decisions } from './quality-lots.jsx';
import { parseQuality } from './quality-decimal.js';
import { readExact } from './order-corrections.jsx';
import './quality.css';

const lotData = ['bloqueos-lote', 'lotes', 'almacenes', 'articulos'];
const tabs = [
  { key: 'controles', title: 'Controles', View: Controls, required: ['controles-calidad', 'productos', 'versiones-producto', 'operaciones-producto'] },
  { key: 'inspecciones', title: 'Inspecciones', View: Inspections, required: ['inspecciones', 'lotes'], optional: ['ordenes-produccion'] },
  { key: 'resultados', title: 'Muestras y resultados', View: Results, required: ['inspecciones', 'lotes'], optional: ['ordenes-produccion'] },
  { key: 'bloqueos', title: 'Bloqueos', View: Blocks, required: lotData, optional: ['reservas-materiales'], inventory: true },
  { key: 'disposiciones', title: 'Disposiciones', View: Decisions, required: [...lotData, 'disposiciones-lote'],
    optional: ['ordenes-produccion', 'operaciones-orden'], inventory: true },
];

export function qualityTabs(session) {
  return tabs.filter(tab => session?.roles.includes('CALIDAD') || (tab.inventory && session?.roles.includes('INVENTARIO')));
}

export function Quality({ id, session }) {
  const available = qualityTabs(session);
  const [key, target] = (id ?? '').split(':');
  const tab = key ? available.find(t => t.key === key) : available[0];
  if (!session) return <p role="status">Consultando permisos…</p>;
  if (!tab) return <Empty>Tu cuenta no tiene acceso a esta vista.</Empty>;
  return <div className="stack quality">
    <Heading title="Calidad" description="Controles de fabricación, seguimiento de muestras y decisiones sobre lotes." />
    <nav className="quality-nav" aria-label="Gestión de calidad">
      {available.map(t => <a key={t.key} href={'#calidad/' + t.key} aria-current={t === tab ? 'page' : undefined}>{t.title}</a>)}
    </nav>
    <QualityPage key={id || tab.key} tab={tab} session={session} target={target} />
  </div>;
}

function QualityPage({ tab, session, target }) {
  const load = useCallback(signal => resources(tab.required, tab.optional ?? [], signal,
    { 'controles-calidad': parseQuality, 'bloqueos-lote': readExact, 'disposiciones-lote': readExact }), [tab]);
  const request = useRequest(load);
  const [message, setMessage] = useState('');
  const View = tab.View;
  return <>
    <div className="split">
      {message ? <p role="status" className="success">{message}</p> : <span />}
      <button disabled={request.pending} onClick={() => { setMessage(''); request.refresh(); }}><Icon name="refresh" /> Actualizar</button>
    </div>
    <Query request={request}>{data => <View data={data} session={session} target={target} pending={request.pending}
      saved={text => { setMessage(text); request.refresh(); }} />}</Query>
  </>;
}
