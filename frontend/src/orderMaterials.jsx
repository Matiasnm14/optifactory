import { useCallback, useState } from 'react';
import { api, collection, post, useRequest } from './api.js';
import { completedOrder, formatPlannedQuantity, lotLabel, showDate } from './metrics.js';
import { Query, Select, Table } from './ui.jsx';

const quantity = value => value == null ? 'Sin verificar' : formatPlannedQuantity(value);
const capacity = material => Math.max(0, material.requerida - material.reservada);
const closed = reservation => ['LIBERADA', 'CANCELADA', 'CONSUMIDA'].includes(reservation.estado?.trim().toUpperCase());

export function needsReplacement(reservation, material) {
  return !closed(reservation) && Boolean(reservation.loteVencimiento && material?.vigenciaRequerida
    && reservation.loteVencimiento < material.vigenciaRequerida);
}

function Reserve({ orderId, material, saved }) {
  const [index, setIndex] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const option = material.opciones[index];
  const maximum = option && Math.min(option.disponible, capacity(material));
  async function submit(event) {
    event.preventDefault();
    if (busy || !option) return;
    const cantidad = new FormData(event.currentTarget).get('quantity');
    if (!(Number(cantidad) > 0)) return setError('Indica una cantidad positiva.');
    setBusy(true);
    setError('');
    try {
      await post('reservas-materiales', { ordenId: orderId, articuloId: material.articuloId,
        almacenId: option.almacenId, loteId: option.loteId, cantidad });
      saved();
    } catch (err) {
      setError(err.message);
      setBusy(false);
    }
  }
  return <form onSubmit={submit}>
    <h4>Reservar {material.nombre || material.codigo || material.articuloId}</h4>
    <Select label="Almacén · lote · disponible" autoFocus required value={index} disabled={busy}
      onChange={event => setIndex(event.target.value)}
      options={material.opciones.map((o, i) => [i, [o.almacen || o.almacenId,
        o.loteId && lotLabel({ id: o.loteId, codigo: o.lote, duplicado: true }),
        quantity(o.disponible) + ' ' + material.unidad].filter(Boolean).join(' · ')])} />
    {option && <label>Cantidad ({material.unidad})
      <input key={index} type="number" name="quantity" step="any" min="0" max={maximum}
        defaultValue={maximum} required disabled={busy} />
    </label>}
    {error && <p role="alert">{error}</p>}
    <button className="primary" disabled={!option || busy}>Confirmar reserva</button>
  </form>;
}

function Events({ id }) {
  const request = useRequest(useCallback(signal =>
    collection('eventos-reserva', signal, { reservaId: id, sort: 'ocurridoEn,desc' }), [id]));
  return <Query request={request}>{events => <EventList events={events} />}</Query>;
}

export function EventList({ events }) {
  return events.length ? <ol>
    {events.map(event => <li key={event.id}>
      <strong>{event.accion === 'LIBERACION' ? 'Liberación' : event.accion === 'RESERVA' ? 'Reserva' : event.accion}
        {' · '}{quantity(event.cantidad)}</strong>
      <small className="block">{showDate(event.ocurridoEn)} · {event.responsableNombre || event.responsableId || 'Sin responsable'}</small>
      {event.motivo && <span>{event.motivo}</span>}
    </li>)}
  </ol> : <p>Sin eventos registrados.</p>;
}

export function ReservationActions({ reservation, saved }) {
  const [expanded, expand] = useState(false);
  return <>
    <Release reservation={reservation} saved={saved} />
    <button aria-expanded={expanded} onClick={() => expand(!expanded)}>
      {expanded ? 'Ocultar historial' : 'Ver historial'}
    </button>
    {expanded && <Events key={reservation.estado} id={reservation.id} />}
  </>;
}

function Release({ reservation, saved }) {
  const [editing, edit] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  if (!(reservation.cantidad > 0) || closed(reservation)) return null;
  if (!editing) return <button onClick={() => edit(true)}>Liberar</button>;
  return <form onSubmit={async event => {
    event.preventDefault();
    if (busy) return;
    const motivo = new FormData(event.currentTarget).get('reason').trim();
    if (!motivo) return setError('Indica el motivo de la liberación.');
    setBusy(true);
    try {
      await post('reservas-materiales/' + reservation.id + '/liberacion', { motivo });
      edit(false);
      saved();
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }}>
    <label>Motivo<input required name="reason" disabled={busy} /></label>
    {error && <p role="alert">{error}</p>}
    <button disabled={busy}>Confirmar liberación</button>
    <button type="button" disabled={busy} onClick={() => { edit(false); setError(''); }}>Cancelar</button>
  </form>;
}

export function NeedsTable({ rows, selected, open, pending, select, reservations = [] }) {
  return <Table caption="Necesidades de materiales" rows={rows}
      headers={['Material', 'Unidad', 'Requerida', 'Reservada', 'Cobertura por fecha', 'Por reservar', 'Disponible', 'Falta en stock', 'Acción']}
      empty="La orden no tiene materiales requeridos."
      row={m => <tr key={m.articuloId}>
        <td>{m.nombre || m.codigo || m.articuloId}</td><td>{m.unidad}</td>
        <td>{quantity(m.requerida)}</td><td>{quantity(m.reservada)}</td>
        <td>{quantity(m.coberturaUtilizable)}
          {m.porLiberar > 0 && <small className="block">
            {quantity(m.porLiberar)} {m.unidad} vencen antes del {m.vigenciaRequerida}.
            {' '}Libera las reservas señaladas abajo y reserva un lote vigente.
          </small>}
        </td>
        <td>{quantity(m.pendiente)}</td>
        <td>{quantity(m.disponible)}</td><td>{quantity(m.faltante)}</td>
        <td>{m.porLiberar > 0 && reservations.some(r => r.articuloId === m.articuloId && needsReplacement(r, m)) &&
          <button disabled={pending} onClick={() => {
            const affected = reservations.find(r => r.articuloId === m.articuloId && needsReplacement(r, m));
            document.getElementById('order-reservation-' + affected.id)?.focus();
          }}>Ver reserva a liberar</button>}
          {open && m.pendiente > 0 && capacity(m) > 0 && (m.disponible > 0 || (m.disponible == null && m.opciones?.length > 0)) &&
          <button disabled={pending} onClick={() => select(selected === m ? null : m)}>
            {selected === m ? 'Cancelar' : 'Reservar'}
          </button>}</td>
      </tr>} />;
}

export function OrderMaterials({ orderId, state, onReservationsChanged }) {
  const [selectedId, setSelectedId] = useState(null);
  const select = material => setSelectedId(material?.articuloId ?? null);
  const [message, setMessage] = useState('');
  const open = !completedOrder.has(state) && state !== 'CANCELADA';
  const request = useRequest(useCallback(async signal => {
    const [rows, reservations] = await Promise.all([
      api('/api/v1/ordenes-produccion/' + orderId + '/materiales', { signal }),
      collection('reservas-materiales', signal, { ordenId: orderId }),
    ]);
    return { rows, reservations };
  }, [orderId]));
  const selected = request.data?.rows.find(m => m.articuloId === selectedId);
  return <section>
    <h3>Materiales de la orden</h3>
    {message && <p role="status">{message}</p>}
    <button onClick={() => { select(null); request.refresh(); }} disabled={request.pending}>Actualizar saldos</button>
    <Query request={request}>{({ rows, reservations }) => <><NeedsTable rows={rows} selected={selected} open={open}
        reservations={reservations} pending={request.pending} select={item => { select(item); setMessage(''); }} />
      {open && !request.pending && selected?.pendiente > 0 && capacity(selected) > 0 && selected.opciones.length > 0 && <Reserve key={selected.articuloId} orderId={orderId} material={selected}
        saved={() => { select(null); setMessage('Reserva registrada.'); request.refresh(); onReservationsChanged?.(); }} />}
      <h4>Reservas de la orden</h4>
      <Table caption="Reservas de la orden" rows={reservations} empty="Esta orden aún no tiene reservas."
        headers={['Material', 'Almacén y lote', 'Cantidad', 'Estado', 'Acciones']}
        row={r => {
          const material = rows.find(m => m.articuloId === r.articuloId);
          const replace = needsReplacement(r, material);
          return <tr key={r.id} id={'order-reservation-' + r.id} tabIndex={replace ? -1 : undefined}>
            <td>{material?.nombre || material?.codigo || r.articuloId}</td>
            <td>{r.almacenNombre || r.almacenId}<small className="block">{r.loteId
              ? lotLabel({ codigo: r.loteCodigo, id: r.loteId, duplicado: true }) : 'Sin lote'}</small></td>
            <td>{quantity(r.cantidad)} {material?.unidad}</td><td>{r.estado}
              {replace && <strong className="block">Liberar para reemplazar · Vencimiento {r.loteVencimiento}</strong>}
            </td>
            <td><ReservationActions reservation={r} saved={() => {
              select(replace ? material : null);
              setMessage(replace ? 'Reserva liberada. Revisa las opciones vigentes para el reemplazo.' : 'Reserva liberada.');
              request.refresh();
              onReservationsChanged?.();
            }} /></td>
          </tr>;
        }} />
    </>}</Query>
  </section>;
}
