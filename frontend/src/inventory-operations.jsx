import { useCallback, useState } from 'react';
import { api, collection, post, useRequest } from './api.js';
import { formatPlannedQuantity, lotLabel } from './metrics.js';
import { FormDialog, Panel, Query, Select, Table } from './ui.jsx';

export const inventoryQuantity = value => value == null ? 'Sin verificar' : formatPlannedQuantity(value);
const decimal = inventoryQuantity;
const articleLabel = item => [item.codigo, item.nombre].filter(Boolean).join(' · ') || item.id;
const pages = resource => `/api/v1/${resource}?`;

function Pagination({ page, totalPages, setPage }) {
  return <nav aria-label="Paginación">
    <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)}>Anterior</button>
    <span> Página {page + 1} de {totalPages || 1} </span>
    <button type="button" disabled={page + 1 >= totalPages} onClick={() => setPage(page + 1)}>Siguiente</button>
  </nav>;
}

export function Stock({ articles, stores, lots, version }) {
  const [page, setPage] = useState(0);
  const [filters, setFilters] = useState({});
  const load = useCallback(signal => api(pages('existencias-inventario') + new URLSearchParams({
    ...filters, page, size: 20,
  }), { signal }), [filters, page, version]);
  const request = useRequest(load);
  return <Panel title="Existencias">
    <form onSubmit={event => {
      event.preventDefault();
      const values = new FormData(event.currentTarget);
      const next = Object.fromEntries([...values].filter(([, value]) => value));
      setPage(0); setFilters(next);
    }}>
      <Select label="Artículo" name="articuloId" placeholder="Todos" options={articles.map(a => [a.id, articleLabel(a)])} />
      <Select label="Almacén" name="almacenId" placeholder="Todos" options={stores.map(a => [a.id, a.nombre || a.id])} />
      <Select label="Lote" name="loteId" placeholder="Todos" options={lots.map(l => [l.id, lotLabel(l)])} />
      <Select label="Uso" name="uso" placeholder="Reserva" options={[
        ['RESERVA', 'Reserva'], ['CONSUMO_PRODUCCION', 'Consumo de producción'],
        ['CONSUMO_MANTENIMIENTO', 'Consumo de mantenimiento'], ['SALIDA_GENERAL', 'Salida general'],
      ]} />
      <label><input type="checkbox" name="ocultarEnCero" value="true" /> Ocultar saldos en cero</label>
      <button>Aplicar filtros</button>
    </form>
    {request.pending ? <p role="status">Consultando existencias…</p> : <Query request={request}>{data => <>
      <Table caption="Existencias" headers={['Artículo', 'Almacén', 'Lote y alcance', 'Existentes', 'Reservadas', 'Bloqueadas', 'Disponible', 'Déficit', 'Estado']}
        rows={data.content} empty="No hay existencias para estos filtros." row={item => <tr key={[item.articuloId, item.almacenId, item.loteId, item.alcance].join(':')}>
          <td>{item.articuloNombre || item.articuloCodigo} <small>{item.unidad}</small></td><td>{item.almacenNombre}</td>
          <td>{item.loteCodigo || item.loteId || 'Sin lote'} <small>{item.alcance}</small></td>
          <td>{decimal(item.existentesExactos ?? item.existentes)}</td><td>{decimal(item.reservadasExactas ?? item.reservadas)}</td>
          <td>{decimal(item.bloqueadasExactas ?? item.bloqueadas)}{item.bloqueoGlobalAplicable != null && <> · Global {decimal(item.bloqueoGlobalAplicableExacto ?? item.bloqueoGlobalAplicable)}</>}</td>
          <td>{decimal(item.disponiblesExactos ?? item.disponibles)}</td><td>{decimal(item.deficitExacto ?? item.deficit)}</td><td>{item.estado === 'NO_VERIFICADO' ? 'No verificado' : 'Verificado'}</td>
        </tr>} />
      <Pagination page={data.page.number} totalPages={data.page.totalPages} setPage={setPage} />
    </>}</Query>}
  </Panel>;
}

export async function postInventoryOnce(resource, storageKey, body) {
  const signature = JSON.stringify(body);
  const previous = JSON.parse(sessionStorage.getItem(storageKey) || 'null');
  if (previous && previous.signature !== signature) throw new Error('Hay un envío pendiente. Reintentá con los mismos datos.');
  const attempt = previous ?? { signature, key: crypto.randomUUID() };
  sessionStorage.setItem(storageKey, JSON.stringify(attempt));
  try {
    const result = await post(resource, { ...body, claveOperacion: attempt.key });
    sessionStorage.removeItem(storageKey);
    return result;
  } catch (error) {
    if (!previous && error.status >= 400 && error.status < 500 && error.status !== 401) sessionStorage.removeItem(storageKey);
    throw error;
  }
}

function MovementForm({ data, session, close, saved }) {
  const storageKey = `inventario:movimiento:${session.usuarioId}`;
  const pending = JSON.parse(sessionStorage.getItem(storageKey) || 'null');
  const previous = pending ? JSON.parse(pending.signature) : null;
  const [type, setType] = useState(previous?.tipo ?? 'ENTRADA');
  const [articleId, setArticleId] = useState(previous?.articuloId ?? '');
  const [originId, setOriginId] = useState(previous?.movimientoOrigenId ?? '');
  const origin = data.movements.find(m => m.id === originId);
  const article = data.articles.find(a => a.id === (origin?.articuloId || articleId));
  return <FormDialog title="Registrar movimiento" close={close} onSaved={saved} submitLabel="Registrar movimiento" onSave={form => {
    const optional = name => form.get(name) || null;
    return postInventoryOnce('movimientos-inventario', storageKey, { tipo: type, articuloId: origin?.articuloId || articleId, almacenId: origin?.almacenId || form.get('almacenId'),
      loteId: origin ? origin.loteId : optional('loteId'), cantidad: form.get('cantidad'),
      operacionOrdenId: type === 'SALIDA' ? optional('operacionOrdenId') : null,
      intervencionId: type === 'SALIDA' ? optional('intervencionId') : null,
      movimientoOrigenId: type === 'DEVOLUCION' ? originId : null });
  }}>
    <Select label="Tipo" value={type} onChange={event => { setType(event.target.value); setOriginId(''); }} required
      options={ [['ENTRADA', 'Entrada'], ['SALIDA', 'Salida'], ['DEVOLUCION', 'Devolución']] } />
    {type === 'DEVOLUCION' ? <Select label="Salida original" value={originId} onChange={e => setOriginId(e.target.value)} required
      options={data.movements.filter(m => m.tipo === 'SALIDA').map(m => [m.id, `${m.id} · ${decimal(m.cantidadExacta ?? m.cantidad)}`])} /> : <>
      <Select label="Artículo" value={articleId} onChange={e => setArticleId(e.target.value)} required options={data.articles.filter(a => a.activo).map(a => [a.id, articleLabel(a)])} />
      <Select label="Almacén" name="almacenId" required defaultValue={previous?.almacenId ?? ''} options={data.stores.filter(a => a.activo).map(a => [a.id, a.nombre || a.id])} />
      {article?.requiereLote && <Select key={articleId} label="Lote" name="loteId" required defaultValue={previous?.loteId ?? ''}
        options={data.lots.filter(l => l.articuloId === articleId).map(l => [l.id, lotLabel(l)])} />}
      {type === 'SALIDA' && <><label>ID de operación de orden, si corresponde<input name="operacionOrdenId" defaultValue={previous?.operacionOrdenId ?? ''} /></label>
        <label>ID de intervención, si corresponde<input name="intervencionId" defaultValue={previous?.intervencionId ?? ''} /></label></>}
    </>}
    {previous && <p>El envío anterior quedó pendiente de confirmación. Reintentá con los datos conservados.</p>}
    <label>Cantidad {article?.unidad}<input name="cantidad" type="number" min="0" step="any" defaultValue={previous?.cantidad ?? ''} required /></label>
  </FormDialog>;
}

export function Movements({ articles, stores, lots, movements, session, onChanged }) {
  const [open, setOpen] = useState(false);
  const [page, setPage] = useState(0);
  const load = useCallback(signal => api(pages('movimientos-inventario') + new URLSearchParams({ page, size: 20, sort: 'registradoEn,desc' }), { signal }), [page]);
  const request = useRequest(load);
  return <Panel title="Movimientos de inventario" meta={<button onClick={() => setOpen(true)}>Registrar movimiento</button>}>
    <Query request={request}>{data => <><Table caption="Movimientos" rows={data.content} empty="No hay movimientos visibles."
      headers={['Fecha', 'Tipo', 'Artículo', 'Almacén', 'Lote', 'Cantidad', 'Origen']} row={m => <tr key={m.id}>
        <td>{m.registradoEn ? new Date(m.registradoEn).toLocaleString('es-BO') : 'Sin fecha'}</td><td>{m.tipo}</td>
        <td>{articles.find(a => a.id === m.articuloId)?.nombre || m.articuloId}</td><td>{stores.find(s => s.id === m.almacenId)?.nombre || m.almacenId}</td>
        <td>{lots.find(l => l.id === m.loteId)?.codigo || m.loteId || 'Sin lote'}</td><td>{decimal(m.cantidadExacta ?? m.cantidad)}</td>
        <td>{m.movimientoOrigenId || m.operacionOrdenId || m.intervencionId || m.detalleRecepcionId || '—'}
          {m.reprocesoId && <small className="block">Reproceso {m.reprocesoId}</small>}</td>
      </tr>} /><Pagination page={data.page.number} totalPages={data.page.totalPages} setPage={setPage} /></>}</Query>
    {open && <MovementForm data={{ articles, stores, lots, movements }} session={session} close={() => setOpen(false)}
      saved={() => { setOpen(false); request.refresh(); onChanged(); }} />}
  </Panel>;
}

function ReceptionForm({ suppliers, areas, close, saved }) {
  const [uncertain, setUncertain] = useState(false);
  return <FormDialog title="Nueva recepción" close={close} onSaved={saved} submitLabel="Crear recepción"
    submitDisabled={uncertain} onSave={async form => {
      try {
        return await post('recepciones', { proveedorId: form.get('proveedorId'), areaId: form.get('areaId'),
          referenciaCompra: form.get('referenciaCompra') || null });
      } catch (error) {
        if (!error.status || error.status >= 500) {
          setUncertain(true);
          throw new Error('No se pudo confirmar el resultado. Cerrá el formulario y revisá el listado de recepciones antes de volver a crearla.');
        }
        throw error;
      }
    }}>
    <Select name="proveedorId" label="Proveedor" required options={suppliers.filter(s => s.activo).map(s => [s.id, s.nombre || s.id])} />
    <Select name="areaId" label="Área" required options={areas.filter(a => a.activo).map(a => [a.id, a.nombre || a.id])} />
    <label>Referencia de compra, si corresponde<input name="referenciaCompra" /></label>
  </FormDialog>;
}

function ReceiptDetailForm({ reception, articles, lots, session, close, saved }) {
  const storageKey = `inventario:detalle:${session.usuarioId}:${reception.id}`;
  const pending = JSON.parse(sessionStorage.getItem(storageKey) || 'null');
  const previous = pending ? JSON.parse(pending.signature) : null;
  const [articleId, setArticleId] = useState(previous?.articuloId ?? '');
  const article = articles.find(a => a.id === articleId);
  return <FormDialog title="Registrar detalle de recepción" close={close} onSaved={saved} submitLabel="Guardar detalle" onSave={form =>
    postInventoryOnce('detalles-recepcion', storageKey, { recepcionId: reception.id, articuloId: articleId, loteId: form.get('loteId') || null,
      cantidad: form.get('cantidad'), cantidadEsperada: form.get('cantidadEsperada') || null,
      referenciaLineaCompra: form.get('referenciaLineaCompra') || null, condicion: form.get('condicion'),
      observaciones: form.get('observaciones') || null })}>
    <Select label="Artículo" value={articleId} onChange={e => setArticleId(e.target.value)} required options={articles.filter(a => a.activo).map(a => [a.id, articleLabel(a)])} />
    {article?.requiereLote && <Select key={articleId} label="Lote" name="loteId" required defaultValue={previous?.loteId ?? ''} options={lots.filter(l => l.articuloId === articleId).map(l => [l.id, lotLabel(l)])} />}
    {previous && <p>El envío anterior quedó pendiente de confirmación. Reintentá con los datos conservados.</p>}
    <label>Cantidad recibida {article?.unidad}<input name="cantidad" type="number" min="0" step="any" defaultValue={previous?.cantidad ?? ''} required /></label>
    {reception.referenciaCompra && <><label>Referencia de línea de compra<input name="referenciaLineaCompra" defaultValue={previous?.referenciaLineaCompra ?? ''} required /></label>
      <label>Cantidad esperada<input name="cantidadEsperada" type="number" min="0" step="any" defaultValue={previous?.cantidadEsperada ?? ''} required /></label></>}
    <Select label="Condición" name="condicion" required defaultValue={previous?.condicion ?? ''} options={[
      ['CONFORME', 'Conforme'], ['DANADO', 'Dañado'], ['PENDIENTE_INSPECCION', 'Pendiente de inspección'],
    ]} />
    <label>Observaciones<textarea name="observaciones" rows={3} defaultValue={previous?.observaciones ?? ''} /></label>
  </FormDialog>;
}

function BookReceipt({ detail, stores, close, saved }) {
  return <FormDialog title="Contabilizar recepción" close={close} onSaved={saved} submitLabel="Contabilizar"
    onSave={form => post(`detalles-recepcion/${detail.id}/contabilizacion`, { almacenId: form.get('almacenId') })}>
    <p>Cantidad recibida {decimal(detail.cantidadExacta ?? detail.cantidad)}</p>
    <Select name="almacenId" label="Almacén" required options={stores.filter(s => s.activo).map(s => [s.id, s.nombre || s.id])} />
  </FormDialog>;
}

export function Receipts({ articles, stores, lots, movements, session, onChanged }) {
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState(null);
  const [dialog, setDialog] = useState(null);
  const load = useCallback(async signal => {
    const [receipts, suppliers, areas, details] = await Promise.all([
      api(pages('recepciones') + new URLSearchParams({ page, size: 20 }), { signal }),
      collection('proveedores', signal), collection('areas', signal), collection('detalles-recepcion', signal),
    ]);
    return { receipts, suppliers, areas, details };
  }, [page]);
  const request = useRequest(load);
  const saved = () => { setDialog(null); request.refresh(); onChanged(); };
  return <Panel title="Recepciones" meta={<button onClick={() => setDialog('create')}>Nueva recepción</button>}>
    <Query request={request}>{data => <>
      <Table caption="Recepciones" headers={['Recepción', 'Proveedor', 'Área', 'Fecha', 'Acciones']} rows={data.receipts.content}
        empty="No hay recepciones visibles." row={r => <tr key={r.id}>
          <td>{r.referenciaCompra || r.id}</td><td>{data.suppliers.find(s => s.id === r.proveedorId)?.nombre || r.proveedorId}</td>
          <td>{data.areas.find(a => a.id === r.areaId)?.nombre || r.areaId}</td>
          <td>{r.recibidaEn ? new Date(r.recibidaEn).toLocaleString('es-BO') : 'Sin fecha'}</td>
          <td><button onClick={() => setSelected(r)}>Ver detalles</button></td>
        </tr>} />
      <Pagination page={data.receipts.page.number} totalPages={data.receipts.page.totalPages} setPage={setPage} />
      {selected && <section><h3>Detalles de {selected.referenciaCompra || selected.id}</h3>
        <button onClick={() => setDialog('detail')}>Agregar detalle</button>
        <Table caption="Detalles de recepción" headers={['Artículo', 'Lote', 'Cantidad', 'Condición', 'Observaciones', 'Contabilización']}
          rows={data.details.filter(d => d.recepcionId === selected.id)} empty="Esta recepción aún no tiene detalles." row={d => {
            const movement = movements.find(m => m.detalleRecepcionId === d.id && m.tipo === 'ENTRADA');
            return <tr key={d.id}><td>{articles.find(a => a.id === d.articuloId)?.nombre || d.articuloId}</td>
              <td>{lots.find(l => l.id === d.loteId)?.codigo || d.loteId || 'Sin lote'}</td><td>{decimal(d.cantidadExacta ?? d.cantidad)}</td>
              <td>{d.condicion}</td><td>{d.observaciones || '—'}</td><td>{movement ? `Movimiento ${movement.id}` :
                d.condicion === 'CONFORME' ? <button onClick={() => setDialog(d)}>Contabilizar</button> : 'Pendiente de revisión'}</td></tr>;
          }} />
      </section>}
      {dialog === 'create' && <ReceptionForm suppliers={data.suppliers} areas={data.areas} close={() => { setDialog(null); request.refresh(); }} saved={saved} />}
      {dialog === 'detail' && selected && <ReceiptDetailForm reception={selected} articles={articles} lots={lots} session={session} close={() => setDialog(null)} saved={saved} />}
      {dialog && typeof dialog === 'object' && <BookReceipt detail={dialog} stores={stores} close={() => setDialog(null)} saved={saved} />}
    </>}</Query>
  </Panel>;
}
