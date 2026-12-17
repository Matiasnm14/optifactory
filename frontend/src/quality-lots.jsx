import { useState } from 'react';
import { byId, lotLabel, normalize, showDate } from './metrics.js';
import { postInventoryOnce } from './inventory-operations.jsx';
import { Badge, FormDialog, Icon, Panel, Select, Table } from './ui.jsx';
import { pendingReconciliation, reconciliationActions, ReconciliationDialog } from './quality-reconciliation.jsx';
import { compareNumber } from 'lossless-json';
import { decimal } from './quality-decimal.js';

const uses = {
  RESERVA: 'Reserva', CONSUMO_PRODUCCION: 'Consumo de producción',
  CONSUMO_MANTENIMIENTO: 'Consumo de mantenimiento', SALIDA_GENERAL: 'Salida general',
};
const decisions = { LIBERACION: 'Liberación', REPROCESO: 'Reproceso', DESCARTE: 'Descarte', DEVOLUCION: 'Devolución a proveedor' };
const blocks = 'bloqueos-lote';
const dispositions = 'disposiciones-lote';
export const quantity = (value, unit) => value == null ? 'Sin verificar' : String(value) + (unit ? ' ' + unit : '');
const required = (form, name) => {
  const value = form.get(name)?.trim();
  if (!value) throw new Error('Completa los campos obligatorios.');
  return value;
};

function labels(data) {
  const lots = byId(data.lotes);
  const stores = byId(data.almacenes);
  const articles = byId(data.articulos);
  return b => {
    const lot = lots.get(b.loteId);
    return [lot ? lotLabel(lot) : b.loteId, articles.get(b.articuloId)?.nombre,
      stores.get(b.almacenId)?.nombre || b.almacenId || 'Sin almacén', b.id.slice(0, 8)].filter(Boolean).join(' · ');
  };
}

export function blockBody(form) {
  const usosRestringidos = form.getAll('usos');
  if (!usosRestringidos.length) throw new Error('Selecciona al menos un uso restringido.');
  return { loteId: required(form, 'loteId'), almacenId: required(form, 'almacenId'), cantidad: required(form, 'cantidad'),
    reservaId: form.get('reservaId')?.trim() || null, motivo: required(form, 'motivo'), usosRestringidos };
}

export function decisionBody(form, block, source) {
  const decision = required(form, 'decision');
  return { bloqueoId: block.id, decision, cantidad: required(form, 'cantidad'), justificacion: required(form, 'justificacion'),
    reprocesoOrigenId: source?.id ?? null, operacionOrdenId: decision === 'REPROCESO' ? required(form, 'operacionOrdenId') : null };
}

function Quantity({ unit }) {
  return <label>Cantidad {unit}<input type="number" name="cantidad" required min="0" step="any" /></label>;
}

function LotDialog({ resource, session, body, scope = '', children, ...props }) {
  const key = 'calidad:' + session.usuarioId + ':' + resource + ':' + scope;
  const attempt = JSON.parse(sessionStorage.getItem(key) || 'null');
  const pending = attempt && JSON.parse(attempt.signature);
  const [uncertain, setUncertain] = useState(false);
  return <FormDialog {...props} submitDisabled={uncertain} onSave={async form => {
    const payload = pending || body(form);
    if (payload.cantidad != null && !(Number(payload.cantidad) > 0)) throw new Error('La cantidad debe ser positiva.');
    try {
      return await postInventoryOnce(resource, key, payload);
    } catch (error) {
      if (sessionStorage.getItem(key)) {
        setUncertain(true);
        throw new Error('No se confirmó el envío. Actualiza el historial antes de reintentar la operación.');
      }
      throw error;
    }
  }}>
    {pending ? <><p>Solo se reenviará la solicitud anterior con su misma clave. Comprueba los datos antes de continuar.</p>
      <dl className="facts">{Object.entries(pending).filter(([, v]) => v != null).map(([k, v]) =>
        <div key={k}><dt>{k}</dt><dd>{String(v)}</dd></div>)}</dl></> : children}
  </FormDialog>;
}

export function BlockDialog({ data, session, close, onSaved }) {
  const [lot, setLot] = useState('');
  const [store, setStore] = useState('');
  const articles = byId(data.articulos);
  const reservations = (data['reservas-materiales'] ?? []).filter(r => r.loteId === lot && r.almacenId === store
    && !['LIBERADA', 'CANCELADA', 'CONSUMIDA'].includes(r.estado?.trim().toUpperCase()));
  return <LotDialog session={session} resource={blocks} body={blockBody} title="Nuevo bloqueo" close={close} onSaved={onSaved}>
    <Select label="Lote" name="loteId" required value={lot} onChange={e => setLot(e.target.value)}
      options={data.lotes.map(l => [l.id, [lotLabel(l), articles.get(l.articuloId)?.nombre, l.id.slice(0, 8)].join(' · ')])} />
    <Select label="Almacén" name="almacenId" required value={store} onChange={e => setStore(e.target.value)}
      options={data.almacenes.filter(s => s.activo).map(s => [s.id, s.nombre || s.id])} />
    <Quantity unit={articles.get(data.lotes.find(l => l.id === lot)?.articuloId)?.unidad} />
    {data['reservas-materiales'] == null ? <label>Identificador de la reserva afectada (opcional)
      <input name="reservaId" placeholder="UUID de la reserva" autoComplete="off"
        pattern="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}" />
      <small className="muted">Si el bloqueo afecta una reserva, pide su identificador a Inventario. Se verificará el lote y el almacén al guardar.</small>
    </label> : reservations.length > 0 && <Select key={lot + store} label="Reserva afectada" name="reservaId" placeholder="Sin vincular"
      options={reservations.map(r => [r.id, r.id + ' · ' + r.cantidad])} />}
    <fieldset><legend>Usos restringidos</legend>
      {Object.entries(uses).map(([value, label]) => <label className="check" key={value}>
        <input type="checkbox" name="usos" value={value} /> {label}</label>)}
    </fieldset>
    <label>Motivo<textarea name="motivo" rows={3} required /></label>
  </LotDialog>;
}

export function Blocks({ data, session, saved }) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const label = labels(data);
  return <Panel title="Bloqueos de lote" meta={session.roles.includes('CALIDAD') &&
    <button className="primary" onClick={() => setOpen(true)}><Icon name="plus" /> Nuevo bloqueo</button>}>
    <div className="filter-bar"><label>Buscar lote, artículo o almacén<input type="search" value={query} onChange={e => setQuery(e.target.value)} /></label></div>
    <Table caption="Bloqueos" headers={['Lote y almacén', 'Motivo y usos', 'Original', 'Restringida', 'Por decidir', 'Estado', 'Acciones']}
      rows={data[blocks].filter(b => normalize(label(b)).includes(normalize(query))).sort((a, b) => new Date(b.bloqueadoEn) - new Date(a.bloqueadoEn))}
      empty="No hay bloqueos para mostrar." row={b => <tr key={b.id}>
        <td data-label="Lote y almacén">{label(b)}<small>{showDate(b.bloqueadoEn)}</small></td>
        <td data-label="Motivo y usos">{b.motivo}<small>{b.usosRestringidos?.split(',').map(u => uses[u] || u).join(', ')}</small></td>
        <td data-label="Original">{quantity(b.cantidad, b.unidad)}</td><td data-label="Restringida">{quantity(b.cantidadRestringida, b.unidad)}</td>
        <td data-label="Por decidir">{quantity(b.pendienteDecision, b.unidad)}</td><td data-label="Estado"><Badge state={b.estado} /></td>
        <td><a href={'#calidad/disposiciones:' + b.id}>Ver decisiones</a></td>
      </tr>} />
    {open && <BlockDialog data={data} session={session} close={() => setOpen(false)}
      onSaved={() => { setOpen(false); saved('Bloqueo registrado.'); }} />}
  </Panel>;
}

export function allowedActions(roles, row) {
  const quality = roles.includes('CALIDAD');
  const pending = row.estado === 'PENDIENTE_EJECUCION';
  return { confirm: pending && roles.includes('INVENTARIO'), cancel: pending && quality,
    remaining: quality && row.estado === 'AUTORIZADA' && row.disponibleReproceso > 0 };
}

export function reprocessBody(block, row, amount) {
  if (!block?.articuloId || !block.loteId || !block.almacenId || !row?.id || !row.operacionOrdenId || row.disponibleReproceso == null) {
    throw new Error('Faltan datos verificables de la autorización. Actualizá o consultá a Calidad.');
  }
  let value;
  try { value = String(decimal(amount)); } catch { throw new Error('Ingresá una cantidad válida.'); }
  if (compareNumber(value, '0') <= 0) throw new Error('La cantidad debe ser positiva.');
  if (compareNumber(value, String(row.disponibleReproceso)) > 0) throw new Error('La cantidad supera el saldo autorizado para reproceso.');
  return { tipo: 'SALIDA', articuloId: block.articuloId, loteId: block.loteId, almacenId: block.almacenId,
    cantidad: value, operacionOrdenId: row.operacionOrdenId, reprocesoId: row.id };
}

const reprocessKey = (session, row) => `inventario:reproceso:${session.usuarioId}:${row.id}`;
function pendingReprocess(session, row) {
  return typeof sessionStorage === 'undefined' ? null : JSON.parse(sessionStorage.getItem(reprocessKey(session, row)) || 'null');
}
function ReprocessDialog({ session, block, row, data, close, onSaved }) {
  const key = reprocessKey(session, row), attempt = pendingReprocess(session, row);
  const previous = attempt && JSON.parse(attempt.signature);
  const operation = data['operaciones-orden']?.find(o => o.id === row.operacionOrdenId);
  const order = data['ordenes-produccion']?.find(o => o.id === operation?.ordenId);
  return <FormDialog title={previous ? 'Reintentar consumo de reproceso' : 'Consumir material de reproceso'} close={close} onSaved={onSaved}
    submitLabel={previous ? 'Reintentar salida' : 'Registrar salida'} onSave={form =>
      postInventoryOnce('movimientos-inventario', key, previous || reprocessBody(block, row, form.get('cantidad')))}>
    {previous ? <><p>La respuesta anterior quedó pendiente. Se reenviarán los mismos datos con la misma clave.</p>
      <p>Cantidad {previous.cantidad} {block?.unidad || ''} · Lote {previous.loteId} · Almacén {previous.almacenId}</p>
      <p>Operación {previous.operacionOrdenId} · Autorización {previous.reprocesoId}</p></> : <>
      <p>{labels(data)(block)}</p><p>Operación de orden: {order?.codigo && `${order.codigo} · `}{operation?.secuencia != null && `Operación ${operation.secuencia} · `}{row.operacionOrdenId}</p>
      <p>Autorizado: {quantity(row.cantidad, block.unidad)} · Pendiente para reproceso: {quantity(row.disponibleReproceso, block.unidad)}</p>
      <p>La orden debe seguir en producción y la reserva vinculada, si existe, debe estar cerrada. Se comprobará el saldo físico al guardar.</p>
      <label>Cantidad a consumir ({block.unidad})<input name="cantidad" inputMode="decimal" required /></label>
    </>}
  </FormDialog>;
}

function DecisionDialog({ session, data, block, action, close, onSaved }) {
  const [decision, setDecision] = useState('');
  const { row, type } = action;
  const common = { close, onSaved, session };
  const summary = <p>{labels(data)(block)} · {block.motivo}</p>;
  if (type === 'confirmar' || type === 'anular') {
    const confirm = type === 'confirmar';
    return <LotDialog {...common} resource={dispositions + '/' + row.id + '/' + type}
      title={confirm ? 'Confirmar salida' : 'Anular salida'} submitLabel={confirm ? 'Registrar salida' : 'Anular salida'}
      body={form => confirm ? {} : { justificacion: required(form, 'justificacion') }}>
      {summary}<p>{decisions[row.decision]} · {quantity(row.cantidad, block.unidad)} · {row.justificacion}</p>
      {confirm ? <p>Se descontará esta cantidad del inventario físico.</p> :
        <label>Justificación<textarea required name="justificacion" rows={3} /></label>}
    </LotDialog>;
  }
  if (type === 'consumir') return <ReprocessDialog session={session} data={data} block={block} row={row} close={close} onSaved={onSaved} />;
  const orders = byId(data['ordenes-produccion']);
  const lot = data.lotes.find(l => l.id === block.loteId);
  const candidates = (data['operaciones-orden'] ?? []).filter(op => {
    const order = orders.get(op.ordenId);
    return order?.estado === 'EN_PRODUCCION' && order.areaId === lot?.areaId;
  });
  return <LotDialog {...common} resource={dispositions} scope={row?.id || block.id} title={row ? 'Decidir remanente' : 'Nueva disposición'}
    body={form => decisionBody(form, block, row)}>
    {summary}
    <p>Pendiente de decisión {quantity(row ? row.disponibleReproceso : block.pendienteDecision, block.unidad)}</p>
    <Select label="Decisión" name="decision" required value={decision} onChange={e => setDecision(e.target.value)}
      options={Object.entries(decisions).filter(([key]) => !row || key !== 'REPROCESO')} />
    {decision === 'REPROCESO' && (data['operaciones-orden'] && data['ordenes-produccion'] ?
      <Select name="operacionOrdenId" label="Operación de destino" required options={candidates.map(op =>
        [op.id, (orders.get(op.ordenId).codigo || op.ordenId) + ' · Operación ' + op.secuencia])} /> :
      <label>Identificador de la operación de destino<input name="operacionOrdenId" required /></label>)}
    {['DESCARTE', 'DEVOLUCION'].includes(decision) && <p>La cantidad seguirá restringida hasta que Inventario confirme la salida.</p>}
    <Quantity unit={block.unidad} />
    <label>Justificación<textarea name="justificacion" rows={3} required /></label>
  </LotDialog>;
}

export function Decisions({ data, session, target, saved, pending }) {
  const [action, setAction] = useState(null);
  const label = labels(data);
  const index = byId(data[blocks]);
  const block = index.get(target);
  const rows = data[dispositions].filter(d => !target || d.bloqueoId === target).sort((a, b) => new Date(b.decididaEn) - new Date(a.decididaEn));
  const canDecide = session.roles.includes('CALIDAD') && block?.pendienteDecision > 0 && block.estado !== 'NO_VERIFICADO';
  return <Panel title="Disposiciones de lote" meta={canDecide && <button className="primary" disabled={pending}
    onClick={() => setAction({ block })}><Icon name="plus" /> Nueva disposición</button>}>
    <div className="filter-bar">
      <Select label="Bloqueo" placeholder="Todos los bloqueos" value={target ?? ''}
        onChange={e => { location.hash = 'calidad/disposiciones' + (e.target.value ? ':' + e.target.value : ''); }}
        options={data[blocks].map(b => [b.id, label(b)])} />
      {block ? <span>Por decidir {quantity(block.pendienteDecision, block.unidad)} · Salida pendiente {quantity(block.pendienteEjecucion, block.unidad)} · Conciliación pendiente {quantity(block.pendienteConciliacion, block.unidad)}</span>
        : <a href="#calidad/bloqueos">Consultar bloqueos</a>}
    </div>
    <Table caption="Disposiciones" headers={['Lote y almacén', 'Decisión', 'Cantidad', 'Justificación', 'Estado', 'Acciones']}
      rows={rows} empty="No hay decisiones registradas para esta selección." row={row => {
        const b = index.get(row.bloqueoId);
        const rights = allowedActions(session.roles, row);
        const reconciliationRetry = pendingReconciliation(session, row);
        const reconciliation = reconciliationActions(session.roles, row, reconciliationRetry);
        const reprocessRetry = session.roles.includes('INVENTARIO') && pendingReprocess(session, row);
        const canConsume = session.roles.includes('INVENTARIO') && row.decision === 'REPROCESO' && row.estado === 'AUTORIZADA'
          && row.disponibleReproceso != null && compareNumber(String(row.disponibleReproceso), '0') > 0;
        return <tr key={row.id}><td data-label="Lote y almacén">{b ? label(b) : row.bloqueoId}<small>{showDate(row.decididaEn)}</small></td>
          <td data-label="Decisión">{decisions[row.decision] || row.decision}</td><td data-label="Cantidad">{quantity(row.cantidad, b?.unidad)}</td>
          <td data-label="Justificación">{row.justificacion}{row.ajuste && <small>Conciliación o ajuste: {row.ajuste.justificacion} · Responsable {row.ajuste.responsableId} · {showDate(row.ajuste.registradaEn)}</small>}</td>
          <td data-label="Estado"><Badge state={row.estado} />{row.movimientoId && <small>Movimiento {row.movimientoId}</small>}</td>
          <td>{b && !pending && <div className="stack">
            {rights.confirm && b.almacenId && <button onClick={() => setAction({ type: 'confirmar', row, block: b })}>Confirmar salida</button>}
            {rights.cancel && <button onClick={() => setAction({ type: 'anular', row, block: b })}>Anular salida</button>}
            {rights.remaining && <button onClick={() => setAction({ row, block: b })}>Decidir remanente</button>}
            {reconciliation.without && <button onClick={() => setAction({ type: 'conciliar-sin', row, block: b })}>{reconciliationRetry ? 'Reintentar conciliación' : 'Conciliar sin salida'}</button>}
            {reconciliation.with && <button onClick={() => setAction({ type: 'conciliar-con', row, block: b })}>{reconciliationRetry ? 'Reintentar conciliación' : 'Acreditar salida existente'}</button>}
            {(reprocessRetry || canConsume) && <button onClick={() => setAction({ type: 'consumir', row, block: b })}>
              {reprocessRetry ? 'Reintentar consumo' : 'Consumir reproceso'}</button>}
          </div>}</td></tr>;
      }} />
    {action && (action.type === 'conciliar-sin' || action.type === 'conciliar-con' ? <ReconciliationDialog session={session} data={data} block={action.block} row={action.row}
      withMovement={action.type === 'conciliar-con'} close={() => { setAction(null); saved(''); }} saved={() => { setAction(null); saved('Conciliación registrada.'); }} /> : <DecisionDialog session={session} data={data} action={action} block={action.block} close={() => setAction(null)}
      onSaved={() => { setAction(null); saved('Disposición actualizada.'); }} />)}
  </Panel>;
}
