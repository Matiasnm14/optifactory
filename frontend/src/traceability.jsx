import { useCallback } from 'react';
import { api, useRequest } from './api.js';
import { showDate, stateLabel } from './metrics.js';
import { Badge, Empty, Panel, Query, Select, Table } from './ui.jsx';

function LotLink({ item }) {
  return item.loteId ? <a href={'#personal/' + item.loteId}>{item.codigoLote || item.codigo || item.loteId}</a>
    : <span className="muted">Sin lote identificado</span>;
}

function Movements({ title, rows, origin }) {
  if (!rows.length) return null;
  return <>
    <h3 className="alert-item">{title}</h3>
    <Table caption={title} headers={['Material', 'Orden', 'Operación', 'Consumo neto']} rows={rows} row={item =>
      <tr key={item.movimientoId}>
        <td>{origin && <LotLink item={item} />}<small className="block">{item.articulo || item.articuloId || 'Sin artículo'}</small></td>
        <td>{item.codigoOrden || item.ordenId}</td>
        <td>{item.operacion || item.operacionOrdenId}</td>
        <td>{item.cantidadNeta == null ? 'Sin verificar' : [item.cantidadNeta, item.unidad].join(' ')}</td>
      </tr>} />
  </>;
}

export function TraceDetail({ data }) {
  const { lote, origen, maquinas, materiales, usos, productosAfectados, calidad, faltantes } = data;
  return <>
    <div className="alert-item">
      <h3>{lote.codigo || lote.id}</h3>
      {origen && <>
        <p>Orden {origen.codigoOrden || origen.ordenId} · {origen.operacion || origen.operacionOrdenId}</p>
        <p>Línea de producción · {origen.linea || origen.lineaId || 'Sin identificar'}</p>
        {maquinas.map(machine => <p key={machine.id}>{machine.nombre || machine.codigo || machine.id}
          {' · '}{machine.vinculo === 'ENVIO_ORDEN' ? 'Destino de envío de la orden' : 'Asignación actual a la línea'}</p>)}
      </>}
    </div>
    <Movements title="Materiales de origen" rows={materiales} origin />
    <Movements title="Operaciones que consumieron este lote" rows={usos} />
    {(materiales.length > 0 || usos.length > 0) &&
      <p className="alert-item muted">Las cantidades corresponden a cada salida de la operación, descontadas sus devoluciones.</p>}
    {productosAfectados.length > 0 && <>
      <h3 className="alert-item">Lotes producidos relacionados</h3>
      {productosAfectados.map(item => <div key={item.loteId} className="alert-item">
        <LotLink item={item} /><small>Orden {item.codigoOrden || item.ordenId}</small>
      </div>)}
    </>}
    <h3 className="alert-item">Inspecciones e incidencias</h3>
    {calidad.inspecciones.map(item => <div key={item.id} className="alert-item">
      <div className="split"><strong>Inspección de {stateLabel(item.alcance).toLowerCase()}</strong>
        <Badge state={item.estado} /></div>
      <small>{showDate(item.realizadaEn)} · {item.cantidadMuestras ?? '—'} muestras · {item.id}</small>
    </div>)}
    {calidad.incidencias.map(item => <div key={item.id} className="alert-item">
      <strong>{stateLabel(item.tipo)} · {stateLabel(item.alcance)}</strong>
      <span>{item.descripcion}</span><small>{showDate(item.fecha)}</small>
    </div>)}
    {!calidad.incidencias.length && <Empty>Sin incidencias visibles.</Empty>}
    {faltantes.length > 0 && <div className="alert-item">
      <h3>Datos faltantes</h3>
      <ul>{faltantes.map(text => <li key={text}>{text}</li>)}</ul>
    </div>}
  </>;
}

function LoadTrace({ id }) {
  const load = useCallback(signal => api('/api/v1/lotes/' + encodeURIComponent(id) + '/trazabilidad', { signal }), [id]);
  const request = useRequest(load);
  return <Query request={request}>{data => <TraceDetail data={data} />}</Query>;
}

export function Traceability({ lots, id, navigate }) {
  return <Panel title="Trazabilidad de lotes" className="lot-trace">
    <div className="alert-item">
      <Select label="Lote de material o producto" value={id || ''} placeholder="Selecciona un lote"
        options={lots.map(item => [item.id, item.codigo ? item.codigo + ' · ' + item.id : item.id])}
        onChange={event => navigate('personal', event.target.value)} />
    </div>
    {id ? <LoadTrace key={id} id={id} /> : !lots.length && <Empty>No hay lotes visibles en tus áreas.</Empty>}
  </Panel>;
}
