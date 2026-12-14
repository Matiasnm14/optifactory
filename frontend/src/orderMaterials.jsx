import { useCallback, useState } from 'react';
import { api, collection, post, useRequest } from './api.js';
import { completedOrder, formatNumber } from './metrics.js';
import { Query, Select, Table } from './ui.jsx';

const quantity = value => value == null ? 'Sin verificar' : formatNumber(value);

function Reserve({ orderId, material, saved }) {
  const [index, setIndex] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const option = material.opciones[index];
  const maximum = option && Math.min(option.disponible, material.pendiente);
  async function submit(event) {
    event.preventDefault();
    if (busy || !option) return;
    const cantidad = new FormData(event.currentTarget).get('quantity');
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
    <Select label="Almacén · lote · disponible" required value={index} disabled={busy}
      onChange={event => setIndex(event.target.value)}
      options={material.opciones.map((o, i) => [i, [o.almacen || o.almacenId,
        o.loteId && ((o.lote?.trim() || 'Lote') + ' (' + o.loteId + ')'),
        quantity(o.disponible) + ' ' + material.unidad].filter(Boolean).join(' · ')])} />
    {option && <label>Cantidad ({material.unidad})
      <input key={index} type="number" name="quantity" step="any" min="0" max={maximum}
        defaultValue={maximum} required disabled={busy} />
    </label>}
    {error && <p role="alert">{error}</p>}
    <button className="primary" disabled={!option || busy}>Confirmar reserva</button>
  </form>;
}

export function Release({ reservation, saved }) {
  const [editing, edit] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  if (['LIBERADA', 'CANCELADA', 'CONSUMIDA'].includes(reservation.estado?.trim().toUpperCase())) return null;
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

export function OrderMaterials({ orderId, state }) {
  const [selected, select] = useState(null);
  const [message, setMessage] = useState('');
  const open = !completedOrder.has(state) && state !== 'CANCELADA';
  const request = useRequest(useCallback(async signal => {
    const [rows, reservations] = await Promise.all([
      api('/api/v1/ordenes-produccion/' + orderId + '/materiales', { signal }),
      collection('reservas-materiales', signal, { ordenId: orderId }),
    ]);
    return { rows, reservations };
  }, [orderId]));
  return <section>
    <h3>Materiales de la orden</h3>
    {message && <p role="status">{message}</p>}
    <button onClick={() => { select(null); request.refresh(); }} disabled={request.pending}>Actualizar saldos</button>
    <Query request={request}>{({ rows, reservations }) => <><Table caption="Necesidades de materiales" rows={rows}
      headers={['Material', 'Unidad', 'Requerida', 'Reservada', 'Por reservar', 'Disponible', 'Falta en stock', 'Acción']}
      empty="La orden no tiene materiales requeridos."
      row={m => <tr key={m.articuloId}>
        <td>{m.nombre || m.codigo || m.articuloId}</td><td>{m.unidad}</td>
        <td>{quantity(m.requerida)}</td><td>{quantity(m.reservada)}</td><td>{quantity(m.pendiente)}</td>
        <td>{quantity(m.disponible)}</td><td>{quantity(m.faltante)}</td>
        <td>{open && m.pendiente > 0 && m.disponible > 0 &&
          <button disabled={request.pending} onClick={() => { select(selected === m ? null : m); setMessage(''); }}>
            {selected === m ? 'Cancelar' : 'Reservar'}
          </button>}</td>
      </tr>} />
      {selected && rows.includes(selected) && <Reserve key={selected.articuloId} orderId={orderId} material={selected}
        saved={() => { select(null); setMessage('Reserva registrada.'); request.refresh(); }} />}
      <h4>Reservas de la orden</h4>
      <Table caption="Reservas de la orden" rows={reservations} empty="Esta orden aún no tiene reservas."
        headers={['Material', 'Almacén y lote', 'Cantidad', 'Estado', 'Acciones']}
        row={r => {
          const material = rows.find(m => m.articuloId === r.articuloId);
          return <tr key={r.id}>
            <td>{material?.nombre || material?.codigo || r.articuloId}</td>
            <td>{r.almacenId}<small className="block">{r.loteId || 'Sin lote'}</small></td>
            <td>{quantity(r.cantidad)} {material?.unidad}</td><td>{r.estado}</td>
            <td><Release reservation={r} saved={() => {
              select(null); setMessage('Reserva liberada.'); request.refresh();
            }} /></td>
          </tr>;
        }} />
    </>}</Query>
  </section>;
}
