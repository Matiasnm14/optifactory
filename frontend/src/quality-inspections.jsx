import { useCallback, useState } from 'react';
import { api, post, put, useRequest } from './api.js';
import { byId, lotLabel, normalize, showDate, stateLabel } from './metrics.js';
import { Badge, Empty, FormDialog, Icon, Panel, Query, Select, Table } from './ui.jsx';

const number = raw => {
  const value = Number(raw);
  if (!raw?.trim() || !Number.isFinite(value) || Math.abs(value) > Number.MAX_SAFE_INTEGER) {
    throw new Error('Indica una medida numérica válida.');
  }
  return value;
};

export function limits(form) {
  const rule = {};
  for (const field of ['minimo', 'maximo']) if (form.get(field)) rule[field] = number(form.get(field));
  if (!Object.keys(rule).length) throw new Error('Indica al menos un límite.');
  if (rule.minimo > rule.maximo) throw new Error('El mínimo supera al máximo.');
  return rule;
}

function criterion(rule) {
  if (!rule || !Object.keys(rule).length || Object.keys(rule).some(k => !['minimo', 'maximo'].includes(k)
    || typeof rule[k] !== 'number') || rule.minimo > rule.maximo) return 'No evaluable · ' + JSON.stringify(rule);
  return [rule.minimo != null && '≥ ' + rule.minimo, rule.maximo != null && '≤ ' + rule.maximo].filter(Boolean).join(' · ');
}

function ControlDialog({ item, versions, operations, close, saved }) {
  const [version, setVersion] = useState(item.versionId || operations.get(item.operacionId)?.versionId || '');
  return <FormDialog title={item.id ? 'Editar control' : 'Nuevo control'} close={close} onSaved={saved}
    onSave={form => {
      const body = { versionId: version, operacionId: form.get('operacionId') || null, nombre: form.get('nombre').trim(),
        unidad: form.get('unidad').trim(), obligatorio: form.has('obligatorio'), criterio: limits(form) };
      return item.id ? put('controles-calidad/' + item.id, body) : post('controles-calidad', body);
    }}>
    <Select label="Versión del producto" required value={version} onChange={e => setVersion(e.target.value)} options={[...versions]} />
    <Select label="Operación" key={version} name="operacionId" placeholder="Toda la versión" defaultValue={item.operacionId ?? ''}
      options={[...operations.values()].filter(o => o.versionId === version).map(o => [o.id, o.secuencia + ' · ' + o.nombre])} />
    <label>Nombre del control<input name="nombre" required defaultValue={item.nombre} /></label>
    <label>Unidad de medida<input name="unidad" required defaultValue={item.unidad} /></label>
    <label>Mínimo<input type="number" step="any" name="minimo" defaultValue={item.criterio?.minimo} /></label>
    <label>Máximo<input type="number" step="any" name="maximo" defaultValue={item.criterio?.maximo} /></label>
    <label className="check"><input name="obligatorio" type="checkbox" defaultChecked={item.obligatorio ?? true} /> Obligatorio</label>
    <p className="muted">Los límites se aplican a nuevas inspecciones. Las anteriores conservan sus criterios.</p>
  </FormDialog>;
}

export function Controls({ data, saved }) {
  const [item, setItem] = useState(null);
  const [query, setQuery] = useState('');
  const products = byId(data.productos);
  const versions = new Map(data['versiones-producto'].map(v => {
    const p = products.get(v.productoId);
    return [v.id, (p ? [p.codigo, p.nombre].filter(Boolean).join(' · ') : v.productoId) + ' · v' + v.version];
  }));
  const operations = byId(data['operaciones-producto']);
  const version = c => versions.get(c.versionId || operations.get(c.operacionId)?.versionId);
  return <Panel title="Controles de calidad" meta={<button className="primary" onClick={() => setItem({})}><Icon name="plus" /> Nuevo control</button>}>
    <div className="filter-bar"><label>Buscar control o producto<input type="search" value={query} onChange={e => setQuery(e.target.value)} /></label></div>
    <Table caption="Controles" headers={['Control', 'Producto y versión', 'Operación', 'Criterio', 'Obligatorio', 'Acciones']}
      rows={data['controles-calidad'].filter(c => normalize([c.nombre, version(c)].join(' ')).includes(normalize(query)))}
      empty="No hay controles para mostrar." row={c => <tr key={c.id}>
        <td data-label="Control">{c.nombre}</td><td data-label="Producto">{version(c) || 'Sin versión'}</td><td data-label="Operación">{c.operacionId ? operations.get(c.operacionId)?.nombre || c.operacionId : 'Toda la versión'}</td>
        <td data-label="Criterio">{criterion(c.criterio)} {c.unidad}</td><td data-label="Obligatorio">{c.obligatorio ? 'Sí' : 'No'}</td>
        <td><button onClick={() => setItem(c)}>Editar</button></td></tr>} />
    {item && <ControlDialog item={item} versions={versions} operations={operations} close={() => setItem(null)}
      saved={() => { setItem(null); saved('Control guardado.'); }} />}
  </Panel>;
}

function origin(row, data) {
  if (row.loteId) return 'Lote ' + lotLabel({ id: row.loteId, codigo: row.codigoLote ?? data.lotes.find(l => l.id === row.loteId)?.codigo });
  return 'Orden ' + (data['ordenes-produccion']?.find(o => o.id === row.ordenId)?.codigo || row.ordenId);
}

export function Inspections({ data, saved }) {
  const [open, setOpen] = useState(false);
  const [status, setStatus] = useState('');
  const lots = data.lotes.filter(l => l.operacionOrigenId);
  const orders = data['ordenes-produccion'] ?? [];
  const [type, setType] = useState(lots.length || !orders.length ? 'loteId' : 'ordenId');
  const rows = data.inspecciones.filter(i => !status || i.estado === status).sort((a, b) => new Date(b.realizadaEn) - new Date(a.realizadaEn));
  return <Panel title="Inspecciones" meta={<button className="primary" onClick={() => setOpen(true)}><Icon name="plus" /> Nueva inspección</button>}>
    <div className="filter-bar"><Select label="Estado" placeholder="Todos" value={status} onChange={e => setStatus(e.target.value)}
      options={[...new Set(data.inspecciones.map(i => i.estado).filter(Boolean))].map(s => [s, stateLabel(s)])} /></div>
    <Table caption="Inspecciones" rows={rows} empty="No hay inspecciones para mostrar."
      headers={['Origen', 'Fecha', 'Muestras previstas', 'Estado', 'Acciones']}
      row={i => <tr key={i.id}><td data-label="Origen">{origin(i, data)}</td><td data-label="Fecha">{showDate(i.realizadaEn)}</td><td data-label="Muestras">{i.cantidadMuestras}</td>
        <td data-label="Estado"><Badge state={i.estado} /></td><td><a href={'#calidad/resultados:' + i.id}>Ver muestras</a></td></tr>} />
    {open && <FormDialog title="Nueva inspección" close={() => setOpen(false)} onSave={form =>
      post('inspecciones', { [type]: form.get(type), cantidadMuestras: Number(form.get('cantidadMuestras')) })}
      onSaved={i => { setOpen(false); saved('Inspección registrada.'); location.hash = 'calidad/resultados:' + i.id; }}>
      <label>Origen<select value={type} onChange={e => setType(e.target.value)}>
        <option value="loteId">Lote de producción</option><option value="ordenId">Orden de producción</option>
      </select></label>
      {type === 'loteId' ? <Select key={type} label="Lote" required name={type} options={lots.map(l => [l.id, lotLabel(l) + ' · ' + l.id.slice(0, 8)])} /> :
        !data['ordenes-produccion'] ? <label>Identificador de la orden<input name="ordenId" required /></label> :
        <Select key={type} label="Orden" required name={type} options={orders.map(o => [o.id, o.codigo || o.id])} />}
      {(type === 'loteId' ? !lots.length : data['ordenes-produccion'] && !orders.length) && <p>No hay registros visibles para este origen.</p>}
      <label>Muestras previstas<input name="cantidadMuestras" type="number" min="1" required defaultValue="1" /></label>
      <p className="muted">Verifica los controles antes de registrar la inspección. Se guardarán los criterios actuales.</p>
    </FormDialog>}
  </Panel>;
}

export function Results({ data, target, saved, pending }) {
  const inspection = data.inspecciones.find(i => i.id === target);
  return <>
    <Panel title="Muestras y resultados">
      <div className="filter-bar"><Select label="Inspección" value={inspection?.id ?? ''}
        onChange={e => { location.hash = 'calidad/resultados' + (e.target.value ? ':' + e.target.value : ''); }}
        options={data.inspecciones.map(i => [i.id, [origin(i, data), showDate(i.realizadaEn), i.id.slice(0, 8)].join(' · ')])} /></div>
      {!inspection && <Empty>Selecciona una inspección para revisar las muestras y los controles.</Empty>}
    </Panel>
    {inspection && !pending && <InspectionDetail key={target} id={target} saved={saved} />}
  </>;
}

function InspectionDetail({ id, saved }) {
  const path = 'inspecciones/' + id;
  const request = useRequest(useCallback(async signal => {
    const detail = await api('/api/v1/' + path, { signal });
    const evaluation = detail.registroPorMuestras ? await api('/api/v1/' + path + '/evaluacion', { signal }) : null;
    return { detail, evaluation };
  }, [path]));
  const [action, setAction] = useState(null);
  return <Query request={request}>{({ detail, evaluation }) => {
    const controls = new Map(detail.controles.map(c => [c.controlId, c]));
    const editable = detail.registroPorMuestras && detail.estado === 'PENDIENTE';
    const missing = evaluation?.muestrasFaltantes ?? [];
    const rows = detail.muestras.flatMap(sample => detail.controles.map(control => ({
      sample, control, result: sample.resultados.find(r => r.controlId === control.controlId),
    })));
    const readings = new Map(evaluation?.mediciones.map(m => [m.resultadoId, m]));
    return <Panel title={'Muestras · ' + detail.muestrasRegistradas + ' de ' + detail.cantidadMuestras} meta={<Badge state={detail.estado} />}>
      <div className="filter-bar">
        {editable && !!missing.length && <button onClick={() => setAction('sample')}>Registrar muestra</button>}
        {editable && evaluation.puedeAprobar && <button className="primary" onClick={() => setAction('approve')}>Aprobar inspección</button>}
        {!!missing.length && <span>Faltan muestras {missing.map(r => r.desde === r.hasta ? r.desde : r.desde + '–' + r.hasta).join(', ')}</span>}
        {evaluation?.bloqueos.map(b => <span key={b.codigo}>{b.detalle}</span>)}
        {evaluation && <span>Controles pendientes {evaluation.controlesFaltantes.length} · Desviaciones {evaluation.desviaciones.length}</span>}
        {!evaluation && <span>Registro histórico de solo lectura</span>}
      </div>
      {evaluation && <Table caption="Mediciones" rows={rows} headers={['Muestra', 'Control', 'Criterio', 'Valor', 'Evaluación', 'Acciones']}
        empty={detail.controles.length ? 'Registra una muestra para ingresar mediciones.' : 'Esta inspección no tiene controles aplicables.'}
        row={({ sample, control, result }) => {
          const reading = readings.get(result?.id);
          return <tr key={sample.id + control.controlId}><td data-label="Muestra">{sample.numero}</td><td data-label="Control">{control.nombre} {control.obligatorio && '(obligatorio)'}</td>
            <td data-label="Criterio">{criterion(control.criterio)} {control.unidad}</td><td data-label="Valor">{result ? JSON.stringify(result.valor) + ' ' + (result.unidad ?? '') : '—'}</td>
            <td data-label="Evaluación">{reading ? <Badge tone={reading.resultado === 'CONFORME' ? 'green' : 'red'} state={reading.resultado} /> : 'Sin medición'}</td>
            <td>{editable && <button onClick={() => setAction({ sample, control, result })}>{result ? 'Corregir' : 'Medir'}</button>}</td></tr>;
        }} />}
      {!!detail.resultadosSinMuestra.length && <Table caption="Resultados históricos" headers={['Control', 'Valor', 'Resultado']}
        rows={detail.resultadosSinMuestra} row={r => <tr key={r.id}><td data-label="Control">{controls.get(r.controlId)?.nombre || r.controlId}</td>
          <td data-label="Valor">{JSON.stringify(r.valor)} {r.unidad}</td><td data-label="Resultado">{stateLabel(r.resultado)}</td></tr>} />}
      {action && <MeasurementDialog action={action} path={path} id={id} missing={missing} close={() => setAction(null)}
        done={() => { setAction(null); saved('Inspección actualizada.'); }} />}
    </Panel>;
  }}</Query>;
}

function MeasurementDialog({ action, path, id, missing, close, done }) {
  if (action === 'sample') return <FormDialog title="Registrar muestra" close={close} onSaved={done}
    onSave={form => post(path + '/muestras', { numero: Number(form.get('numero')) })}>
    <label>Número de muestra<input name="numero" type="number" required min="1" defaultValue={missing[0].desde} /></label>
  </FormDialog>;
  if (action === 'approve') return <FormDialog title="Aprobar inspección" close={close} onSaved={done}
    submitLabel="Confirmar aprobación" onSave={() => post(path + '/aprobar', {})}>
    <p>Al aprobar la inspección se cerrará el registro de muestras y mediciones.</p>
  </FormDialog>;
  const { sample, control, result } = action;
  return <FormDialog title={result ? 'Corregir medición' : 'Registrar medición'} close={close} onSaved={done} onSave={form => {
    const body = { inspeccionId: id, muestraId: sample.id, controlId: control.controlId,
      valor: number(form.get('valor')), unidad: control.unidad };
    return result ? put('resultados-inspeccion/' + result.id, body) : post('resultados-inspeccion', body);
  }}>
    <p>Muestra {sample.numero} · {control.nombre} · {criterion(control.criterio)} {control.unidad}</p>
    <label>Valor medido<input type="number" step="any" name="valor" required defaultValue={result?.valor} /></label>
  </FormDialog>;
}
