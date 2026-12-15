import { formatNumber } from './metrics.js';
import { formatOrderDate, formatOrderQuantity } from './order-detail.js';
import { OrderPagedTable } from './order-paged-table.jsx';
import { Badge } from './ui.jsx';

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

export function OrderResources({ orderId, timeZone, reservationsVersion }) {
  const formatter = new Intl.DateTimeFormat('es-BO', { dateStyle: 'medium', timeStyle: 'short', timeZone });
  const date = value => formatOrderDate(value, formatter);
  const now = Date.now();
  return <>
    <OrderPagedTable orderId={orderId} resource="asignaciones" title="Asignaciones de personal"
      empty="No hay asignaciones vinculadas a esta orden."
      headers={['Persona', 'Operación', 'Línea registrada', 'Inicio', 'Fin', 'Estado']} row={item => <>
        <td>{item.persona || 'Sin datos'}</td>
        <td>{item.operacion || (item.secuencia == null ? 'Sin datos' : `Operación ${item.secuencia}`)}</td>
        <td>{item.linea || 'Sin datos'}</td><td>{date(item.inicio)}</td><td>{date(item.fin)}</td>
        <td><Badge>{assignmentStatus(item, now)}</Badge></td>
      </>} />
    <OrderPagedTable key={reservationsVersion} orderId={orderId} resource="reservas" title="Reservas de materiales"
      empty="No hay reservas vinculadas a esta orden."
      headers={['Material', 'Cantidad reservada', 'Almacén', 'Lote', 'Estado']} row={item => <>
        <td>{item.material || item.codigoMaterial || 'Sin datos'}</td>
        <td>{formatOrderQuantity(item.cantidad, item.unidad)}</td><td>{item.almacen || 'Sin datos'}</td>
        <td>{item.conLote ? item.lote || 'Sin código' : 'Sin lote'}</td>
        <td>{item.estado ? <Badge state={item.estado} tone={item.estado.trim().toUpperCase() === 'ACTIVA' ? 'green' : 'neutral'} />
          : 'Sin datos'}</td>
      </>} />
    <OrderPagedTable orderId={orderId} resource="paradas" title="Paradas vinculadas"
      empty="No hay paradas vinculadas a esta orden."
      headers={['Máquina', 'Línea registrada', 'Causa o descripción', 'Inicio', 'Fin', 'Duración']} row={item => <>
        <td>{item.maquinaId ? <a href={`#equipos/${item.maquinaId}`}>{item.maquina || item.codigoMaquina || 'Ver máquina'}</a> : 'Sin datos'}</td>
        <td>{item.linea || 'Sin datos'}</td><td>{item.causa || item.descripcion || 'Sin datos'}</td>
        <td>{date(item.inicio)}</td><td>{item.activa ? <Badge tone="amber">En curso</Badge> : date(item.fin)}</td>
        <td>{durationLabel(item.duracionSegundos)}</td>
      </>} />
  </>;
}
