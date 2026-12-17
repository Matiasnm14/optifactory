import { useCallback, useState } from 'react';
import { parse, isLosslessNumber } from 'lossless-json';
import { api, collection, post, resources, useRequest, write } from './api.js';
import { FormDialog, Panel, Query, Select, Table } from './ui.jsx';

const corrections = 'correcciones-produccion';
const date = value => value ? new Date(value).toLocaleString('es') : 'Sin fecha';
const labels = { procesadas: 'Procesadas', aceptadas: 'Aceptadas', rechazadas: 'Rechazadas', pendientes: 'Pendientes' };
const fields = Object.keys(labels);
// BigDecimal puede serializar fracciones pequeñas como 1E-8.
function decimalText(number) {
  const raw = String(number);
  if (!/[eE]/.test(raw)) return raw;
  const [mantissa, exponent] = raw.split(/[eE]/);
  const [whole, fraction = ''] = mantissa.replace(/^-/, '').split('.');
  const digits = whole + fraction;
  const point = whole.length + Number(exponent);
  const sign = raw.startsWith('-') ? '-' : '';
  if (point <= 0) return sign + '0.' + '0'.repeat(-point) + digits;
  if (point >= digits.length) return sign + digits.padEnd(point, '0');
  return sign + digits.slice(0, point) + '.' + digits.slice(point);
}

export const readExact = text => parse(text, (_, v) => isLosslessNumber(v) ? decimalText(v) : v);

export function correctionBody(context, form, final) {
  const motivo = form.get('motivo').trim();
  if (!motivo) throw new Error('Indica el motivo de la corrección.');
  const values = fields.map(k => form.get(k).trim().replace(',', '.'));
  if (values.some(v => !/^\d+(?:\.\d+)?$/.test(v))) throw new Error('Usa cantidades decimales no negativas.');
  const places = Math.max(...values.map(v => v.split('.')[1]?.length ?? 0));
  const [total, good, bad, pending] = values.map(v => {
    const [whole, fraction = ''] = v.split('.');
    return BigInt(whole + fraction.padEnd(places, '0'));
  });
  if (good + bad + pending !== total) throw new Error('Las aceptadas, rechazadas y pendientes deben sumar las procesadas.');
  if (final && pending) throw new Error('Un resultado final debe tener cero pendientes.');
  return { tipoOrigen: context.tipoOrigen, origenId: context.origenId,
    ultimaCorreccionIdEsperada: context.ultimaCorreccionId ?? null, motivo,
    cantidades: Object.fromEntries(fields.map((k, i) => [k, values[i]])) };
}

export async function sendCorrection(key, body, closed, storage = sessionStorage, send = post, makeKey = () => crypto.randomUUID()) {
  const signature = JSON.stringify(body);
  const previous = JSON.parse(storage.getItem(key) || 'null');
  if (previous && previous.signature !== signature) throw new Error('Hay una corrección pendiente. Reintentá o revisá el historial antes de descartarla.');
  const attempt = previous ?? { signature, claveOperacion: makeKey() };
  storage.setItem(key, JSON.stringify(attempt));
  try {
    await send(corrections, { ...body, claveOperacion: attempt.claveOperacion });
  } catch (error) {
    if (!previous && error.status >= 400 && error.status < 500 && error.status !== 401) storage.removeItem(key);
    if (closed && error.status === 403) throw new Error('Verifica tu rol de Supervisión y solicita a Administración la habilitación para el área de esta orden cerrada.');
    throw error;
  }
  storage.removeItem(key);
}

export function OrderCorrections({ order, userId, onChanged }) {
  const [open, toggle] = useState(false);
  return <Panel title="Correcciones de producción" meta={<button aria-expanded={open} onClick={() => toggle(!open)}>
    {open ? 'Ocultar correcciones' : 'Consultar correcciones'}</button>}>
    {open && <Origins orderId={order.id} userId={userId} onChanged={onChanged} />}
  </Panel>;
}

export function sources(orderId, operations, records, reports) {
  const steps = new Map(operations.filter(o => o.ordenId === orderId).map(o => [o.id, o.secuencia]));
  return [
    ...reports.map((r, i) => ({ ...r, tipoOrigen: 'REPORTE_GLOBAL', obsolete: i !== 0,
      label: 'Reporte global ' + r.revision + (r.resultadoFinal ? ' · Final' : '') + (i ? ' · Histórico' : ' · Vigente') })),
    ...records.filter(r => steps.has(r.operacionOrdenId)).map(r => ({ ...r, tipoOrigen: 'AVANCE_OPERACION',
      label: 'Avance de operación ' + steps.get(r.operacionOrdenId) })),
  ];
}

function Origins({ orderId, userId, onChanged }) {
  const [selection, select] = useState('');
  const request = useRequest(useCallback(async signal => {
    const [ops, records, reports, history] = await Promise.all([
      collection('operaciones-orden', signal, { ordenId: orderId }),
      collection('registros-produccion', signal, {}, readExact),
      collection('ordenes-produccion/' + orderId + '/avance/reportes', signal, {}, readExact),
      collection(corrections, signal, {}, readExact),
    ]);
    return { choices: sources(orderId, ops, records, reports), history };
  }, [orderId]));
  return <Query request={request}>{({ choices, history }) => {
    const key = r => r.tipoOrigen + ':' + r.id;
    const item = choices.find(r => key(r) === selection);
    return <>
      {choices.length ? <Select label="Registro de origen" value={selection} onChange={e => select(e.target.value)}
        options={choices.map(r => [key(r), r.label + ' · ' + date(r.registradoEn) + ' · ' + r.id.slice(-8)])} />
        : <p>La orden no tiene avances ni reportes visibles.</p>}
      {item && <CorrectionDetail key={selection} item={item} orderId={orderId} userId={userId} onChanged={onChanged}
        reload={request.refresh} history={history.filter(h => h.tipoOrigen ? h.tipoOrigen === item.tipoOrigen && h.origenId === item.id
          : item.tipoOrigen === 'AVANCE_OPERACION' && h.registroId === item.id).sort((a, b) => b.revision - a.revision)} />}
    </>;
  }}</Query>;
}

function Breakdown({ values }) {
  return <>{fields.map(k => <div key={k}>{labels[k]} {values?.[k] ?? (k === 'procesadas' ? values?.total : null) ?? 'Sin dato'}</div>)}</>;
}

function CorrectionDetail({ item, orderId, userId, onChanged, history, reload }) {
  const [editing, edit] = useState(false);
  const [discarding, setDiscarding] = useState(false);
  const storageKey = ['optifactory', corrections, userId, item.tipoOrigen, item.id].join(':');
  const pending = JSON.parse(sessionStorage.getItem(storageKey) || 'null');
  const request = useRequest(useCallback(async signal => {
    const params = new URLSearchParams({ tipoOrigen: item.tipoOrigen, origenId: item.id });
    const c = await api('/api/v1/' + corrections + '/contexto?' + params, { signal }, readExact);
    if (c.ordenId !== orderId) throw new Error('El origen ya no corresponde a esta orden.');
    return c;
  }, [item, orderId]));
  return <Query request={request}>{c => <>
    <p>{item.tipoOrigen === 'AVANCE_OPERACION'
      ? 'Este avance no cambia el acumulado de la orden. Si ya hay una porción raíz, conserva su total procesado. Las divisiones y los pasos se mantienen.'
      : item.obsolete ? 'Solo puedes corregir el reporte global más reciente.'
        : 'La corrección reemplaza el acumulado vigente de la orden.'}</p>
    <Table headers={['Valores', ...Object.values(labels)]} rows={[['Original', item], ['Vigente', c.cantidades]]}
      row={([name, values]) => <tr key={name}><td>{name} · {c.unidad}</td>
        {fields.map(k => <td key={k}>{values?.[k] ?? (k === 'procesadas' ? values?.total : null) ?? 'Sin dato'}</td>)}</tr>} />
    {c.estado === 'CERRADA' && <p>Necesitas una habilitación de Administración para esta área. La orden seguirá cerrada.</p>}
    {c.estado === 'CANCELADA' && <p>Las órdenes canceladas solo permiten consultar el historial.</p>}
    <div className="form-actions"><button onClick={reload}>Actualizar contexto</button>
      {!pending && !item.obsolete && c.estado !== 'CANCELADA' && <button className="primary" onClick={() => edit(true)}>Registrar corrección</button>}</div>
    {pending && <div className="alert-item"><p>Hay una corrección pendiente de confirmación. Reintentá con los datos originales o revisá el historial antes de descartarla.</p>
      <button onClick={() => edit(true)}>Reintentar corrección pendiente</button>
      <button onClick={() => setDiscarding(true)}>Descartar corrección pendiente</button></div>}
    <h3>Historial de correcciones</h3>
    <Table headers={['Revisión', 'Antes', 'Después', 'Motivo', 'Responsable']} rows={history} empty="Sin correcciones."
      row={r => <tr key={r.id}><td>{r.revision ?? 'Histórica'}<div>{date(r.corregidoEn)}</div></td>
        <td><Breakdown values={r.valoresAnteriores} /></td><td><Breakdown values={r.valoresNuevos} /></td>
        <td>{r.motivo}</td><td>{r.responsableId}{r.habilitacionId && <div>Habilitación {r.habilitacionId}</div>}</td></tr>} />
    {discarding && <FormDialog title="Descartar corrección pendiente" close={() => setDiscarding(false)} submitLabel="Descartar" onSaved={() => { setDiscarding(false); reload(); }}
      onSave={() => { sessionStorage.removeItem(storageKey); return Promise.resolve(); }}>
      <p>Antes de descartar, comprobá en el historial si la corrección se guardó. Al descartarla se pierde la clave del reintento.</p>
    </FormDialog>}
    {editing && <FormDialog title={pending ? 'Reintentar corrección pendiente' : 'Registrar corrección'} close={() => edit(false)} onSaved={onChanged}
      onSave={form => sendCorrection(storageKey,
        pending ? JSON.parse(pending.signature) : correctionBody(c, form, item.resultadoFinal), c.estado === 'CERRADA')}>
      <p>{item.label} · {date(item.registradoEn)}. Indica el nuevo desglose completo en {c.unidad}.</p>
      {pending ? <><p>Se enviarán los datos originales con la misma clave.</p>
        <Breakdown values={JSON.parse(pending.signature).cantidades} /><p>Motivo: {JSON.parse(pending.signature).motivo}</p></> : <>
      {fields.map(k => <label key={k}>{labels[k]}<input name={k} required inputMode="decimal"
        readOnly={k === 'pendientes' && item.resultadoFinal} defaultValue={k === 'pendientes' && item.resultadoFinal ? '0' : c.cantidades?.[k] ?? ''} /></label>)}
      <label>Motivo<textarea name="motivo" maxLength={2000} required /></label>
      </>}
    </FormDialog>}
  </>}</Query>;
}

const grants = corrections + '/habilitaciones-orden-cerrada';
const loadGrants = signal => resources([grants, 'usuarios', 'areas'], [], signal);

export function ClosedOrderPermissions() {
  const [open, toggle] = useState(false);
  return <Panel title="Correcciones de órdenes cerradas" meta={<button onClick={() => toggle(!open)} aria-expanded={open}>
    {open ? 'Ocultar habilitaciones' : 'Gestionar habilitaciones'}</button>}>
    {open && <PermissionList />}
  </Panel>;
}

function PermissionList() {
  const request = useRequest(loadGrants);
  const [action, setAction] = useState(null);
  const [user, setUser] = useState('');
  const close = () => { setAction(null); setUser(''); };
  const saved = () => { close(); request.refresh(); };
  return <Query request={request}>{data => {
    const users = new Map(data.usuarios.map(u => [u.id, u]));
    const areas = new Map(data.areas.map(a => [a.id, a.nombre]));
    const available = data.areas.filter(a => users.get(user)?.areasIds?.includes(a.id) &&
      !data[grants].some(g => g.usuarioId === user && g.areaId === a.id && !g.retiradaEn));
    return <>
      <p>La habilitación requiere Supervisión de Producción y acceso vigente al área de la orden.</p>
      <button onClick={() => setAction({})}>Otorgar habilitación</button>
      <Table headers={['Usuario', 'Área', 'Otorgada', 'Retiro']} rows={data[grants]} empty="Sin habilitaciones."
        row={g => <tr key={g.id}><td>{users.get(g.usuarioId)?.nombre ?? g.usuarioId}</td>
          <td>{areas.get(g.areaId) ?? g.areaId}</td><td>{date(g.otorgadaEn)}</td>
          <td>{g.retiradaEn ? date(g.retiradaEn) : <button onClick={() => setAction(g)}>Retirar</button>}</td></tr>} />
      {action && (action.id ? <FormDialog title="Retirar habilitación" close={close} onSaved={saved} submitLabel="Confirmar retiro"
        onSave={() => write(grants + '/' + action.id, undefined, 'DELETE')}>
        <p>Se retirará el permiso de {users.get(action.usuarioId)?.nombre ?? action.usuarioId} en {areas.get(action.areaId) ?? action.areaId}. Se conserva el historial.</p>
      </FormDialog> : <FormDialog title="Otorgar habilitación" close={close} onSaved={saved}
        onSave={form => post(grants, { usuarioId: user, areaId: form.get('areaId') })}>
        <Select required label="Usuario" name="usuarioId" value={user} onChange={e => setUser(e.target.value)}
          options={data.usuarios.filter(u => u.activo).map(u => [u.id, u.nombre + ' · ' + u.referenciaAutenticacion])} />
        <Select key={user} required label="Área" name="areaId" options={available.map(a => [a.id, a.nombre])} />
        {user && !available.length && <p>No hay áreas asignadas pendientes de habilitar.</p>}
      </FormDialog>)}
    </>;
  }}</Query>;
}
