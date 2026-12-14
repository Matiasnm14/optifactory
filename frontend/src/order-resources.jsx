import { useCallback, useState } from 'react';
import { useRequest } from './api.js';
import { formatNumber } from './metrics.js';
import { formatOrderQuantity, loadOrderResourcePage } from './order-detail.js';
import { Badge, Notice, Panel, Query, Table } from './ui.jsx';

function ResourceTable({ orderId, resource, title, empty, headers, row }) {
  const [page, setPage] = useState(0);
  const load = useCallback(signal => loadOrderResourcePage(orderId, resource, page, signal), [orderId, resource, page]);
  const request = useRequest(load);
  return <Panel title={title}>
    {request.error?.status === 404 ? <Notice error={request.error} /> :
      <Query request={request}>{data => <>
        <Table caption={title} headers={headers} rows={data.content} empty={empty}
          row={item => <tr key={item.id}>{row(item)}</tr>} />
        {(data.page.totalPages > 1 || page > 0) && <nav className="order-resource-pagination" aria-label={`Páginas de ${title.toLowerCase()}`}>
          <button type="button" disabled={request.pending || page === 0} onClick={() => setPage(page - 1)}>Anterior</button>
          <span aria-live="polite">Página {page + 1} de {data.page.totalPages || 1}</span>
          <button type="button" disabled={request.pending || page + 1 >= data.page.totalPages}
            onClick={() => setPage(page + 1)}>Siguiente</button>
        </nav>}
      </>}</Query>}
  </Panel>;
}

function assignmentStatus({ inicio, fin }, now) {
  const start = Date.parse(inicio);
  const end = Date.parse(fin);
  if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) return 'Sin datos';
  if (now < start) return 'Próxima';
  return now < end ? 'Vigente' : 'Terminada';
}

function durationLabel(seconds) {
  if (seconds == null) return 'Sin datos';
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  return [hours > 0 && `${formatNumber(hours)} h`, minutes > 0 && `${minutes} min`, `${seconds % 60} s`]
    .filter(Boolean).join(' ');
}

export function OrderResources({ orderId, timeZone }) {
  const formatter = new Intl.DateTimeFormat('es-BO', { dateStyle: 'medium', timeStyle: 'short', timeZone });
  const date = value => value ? formatter.format(new Date(value)) : 'Sin fecha';
  const now = Date.now();
  return <>
    <ResourceTable orderId={orderId} resource="asignaciones" title="Asignaciones de personal"
      empty="No hay asignaciones vinculadas a esta orden."
      headers={['Persona', 'Operación', 'Línea registrada', 'Inicio', 'Fin', 'Estado']} row={item => <>
        <td>{item.persona || 'Sin datos'}</td>
        <td>{item.operacion || (item.secuencia == null ? 'Sin datos' : `Operación ${item.secuencia}`)}</td>
        <td>{item.linea || 'Sin datos'}</td><td>{date(item.inicio)}</td><td>{date(item.fin)}</td>
        <td><Badge>{assignmentStatus(item, now)}</Badge></td>
      </>} />
    <ResourceTable orderId={orderId} resource="reservas" title="Reservas de materiales"
      empty="No hay reservas vinculadas a esta orden."
      headers={['Material', 'Cantidad reservada', 'Almacén', 'Lote', 'Estado']} row={item => <>
        <td>{item.material || item.codigoMaterial || 'Sin datos'}</td>
        <td>{formatOrderQuantity(item.cantidad, item.unidad)}</td><td>{item.almacen || 'Sin datos'}</td>
        <td>{item.conLote ? item.lote || 'Sin código' : 'Sin lote'}</td>
        <td><Badge state={item.estado} tone={item.estado?.trim().toUpperCase() === 'ACTIVA' ? 'green' : 'neutral'} /></td>
      </>} />
    <ResourceTable orderId={orderId} resource="paradas" title="Paradas vinculadas"
      empty="No hay paradas vinculadas a esta orden."
      headers={['Máquina', 'Línea registrada', 'Causa o descripción', 'Inicio', 'Fin', 'Duración']} row={item => <>
        <td>{item.maquinaId ? <a href={`#equipos/${item.maquinaId}`}>{item.maquina || item.codigoMaquina || 'Ver máquina'}</a> : 'Sin datos'}</td>
        <td>{item.linea || 'Sin datos'}</td><td>{item.causa || item.descripcion || 'Sin datos'}</td>
        <td>{date(item.inicio)}</td><td>{item.activa ? <Badge tone="amber">En curso</Badge> : date(item.fin)}</td>
        <td>{durationLabel(item.duracionSegundos)}</td>
      </>} />
  </>;
}
