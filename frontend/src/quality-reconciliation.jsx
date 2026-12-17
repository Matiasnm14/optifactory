import { useCallback, useState } from 'react';
import { api, useRequest } from './api.js';
import { postInventoryOnce } from './inventory-operations.jsx';
import { FormDialog, Query } from './ui.jsx';
import { showDate } from './metrics.js';

export const reconciliationKey = (session, row) => `calidad:conciliacion:${session.usuarioId}:${row.id}`;
export function pendingReconciliation(session, row) {
  if (typeof sessionStorage === 'undefined') return null;
  const stored = sessionStorage.getItem(reconciliationKey(session, row));
  if (!stored) return null;
  try { const attempt = JSON.parse(stored); return JSON.parse(attempt.signature); } catch { return null; }
}

export function reconciliationActions(roles, row, pending) {
  const eligible = row.estado === 'PENDIENTE_CONCILIACION';
  if (pending) return { without: !pending.movimientoId && roles.includes('CALIDAD'), with: !!pending.movimientoId && roles.includes('INVENTARIO') };
  return { without: eligible && roles.includes('CALIDAD'), with: eligible && roles.includes('INVENTARIO') };
}

function MovementPicker({ block, data, value, setValue }) {
  const [page, setPage] = useState(0);
  const load = useCallback(signal => api(`/api/v1/movimientos-inventario?page=${page}&size=20`, { signal }), [page]);
  const request = useRequest(load);
  const article = data.articulos.find(a => a.id === block.articuloId);
  return <>
    <p>Buscá una salida existente del mismo lote y cantidad. La API verificará la evidencia al confirmar.</p>
    <label>Identificador del movimiento de salida<input name="movimientoId" required value={value}
      onChange={e => setValue(e.target.value)} placeholder="UUID del movimiento" /></label>
    <Query request={request}>{result => <>
      <p>Salidas del lote en esta página de movimientos. También podés ingresar un identificador directamente.</p>
      {result.content.filter(m => m.tipo === 'SALIDA' && m.loteId === block.loteId && m.articuloId === block.articuloId).map(m =>
        <button type="button" key={m.id} onClick={() => setValue(m.id)} aria-pressed={value === m.id}>
          {showDate(m.registradoEn)} · {m.cantidadExacta ?? m.cantidad} {article?.unidad || block.unidad || ''} · {data.almacenes.find(a => a.id === m.almacenId)?.nombre || m.almacenId} · {m.id}
        </button>)}
      <nav aria-label="Páginas de movimientos">
        <button type="button" disabled={page === 0} onClick={() => setPage(p => p - 1)}>Anterior</button>
        <span> Página {page + 1} de {result.page.totalPages || 1} </span>
        <button type="button" disabled={page + 1 >= result.page.totalPages} onClick={() => setPage(p => p + 1)}>Siguiente</button>
      </nav>
    </>}</Query>
  </>;
}

export function ReconciliationDialog({ session, data, block, row, withMovement, close, saved }) {
  const key = reconciliationKey(session, row);
  const previous = pendingReconciliation(session, row);
  const [movement, setMovement] = useState('');
  const [uncertain, setUncertain] = useState(false);
  return <FormDialog title={previous ? 'Reintentar conciliación' : withMovement ? 'Acreditar salida existente' : 'Conciliar sin salida'}
    close={close} onSaved={saved} submitDisabled={uncertain} submitLabel={previous ? 'Reintentar' : 'Confirmar conciliación'}
    onSave={async form => {
      const body = previous || { justificacion: String(form.get('justificacion') || '').trim(), ...(withMovement ? { movimientoId: String(form.get('movimientoId') || '').trim() } : {}) };
      if (!body.justificacion || (withMovement && !body.movimientoId)) throw new Error('Completá la justificación y los datos requeridos.');
      try { return await postInventoryOnce(`disposiciones-lote/${row.id}/conciliar`, key, body); }
      catch (error) {
        if (sessionStorage.getItem(key)) { setUncertain(true); throw new Error('El resultado no se confirmó. Cerrá y actualizá el historial para reintentar con los mismos datos.'); }
        throw error;
      }
    }}>
    <p>Lote {block.loteId} · Artículo {block.articuloId} · Almacén {block.almacenId || 'Sin almacén'} · Cantidad {row.cantidad} {block.unidad || ''}</p>
    {previous ? <><p>Se reenviará la solicitud anterior con la misma clave.</p><p>{previous.movimientoId ? `Salida ${previous.movimientoId}` : 'Sin salida física'} · {previous.justificacion}</p></> : <>
      {withMovement ? <MovementPicker block={block} data={data} value={movement} setValue={setMovement} /> :
        <p>La cantidad volverá a estar pendiente de decisión y seguirá restringida hasta que Calidad decida su destino.</p>}
      <label>Justificación<textarea name="justificacion" required rows={3} /></label>
    </>}
  </FormDialog>;
}
