import { useCallback } from 'react';
import { api, useRequest } from './api.js';
import { formatNumber } from './metrics.js';
import { Query, Table } from './ui.jsx';

const quantity = value => value == null ? 'Sin verificar' : formatNumber(value);

export function OrderMaterials({ orderId }) {
  const request = useRequest(useCallback(signal =>
    api('/api/v1/ordenes-produccion/' + orderId + '/materiales', { signal }), [orderId]));
  return <section>
    <h3>Materiales de la orden</h3>
    <Query request={request}>{rows => <Table caption="Necesidades de materiales" rows={rows}
      headers={['Material', 'Unidad', 'Requerida', 'Reservada', 'Por reservar', 'Disponible', 'Falta en stock']}
      empty="La orden no tiene materiales requeridos."
      row={m => <tr key={m.articuloId}>
        <td>{m.nombre || m.codigo || m.articuloId}</td><td>{m.unidad}</td>
        <td>{quantity(m.requerida)}</td><td>{quantity(m.reservada)}</td><td>{quantity(m.pendiente)}</td>
        <td>{quantity(m.disponible)}</td><td>{quantity(m.faltante)}</td>
      </tr>} />}</Query>
  </section>;
}
