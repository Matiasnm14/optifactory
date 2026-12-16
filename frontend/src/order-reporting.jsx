import { useCallback, useState } from 'react';
import { api, collection, post, put, useRequest } from './api.js';
import { FormDialog, Panel, Query, Select } from './ui.jsx';

function Quantities({ global, previous }) {
  return <>
    <label>{global ? 'Procesadas acumuladas' : 'Total procesado'}<input name="total" type="number" min="0" step="any" defaultValue={previous?.procesadas ?? previous?.total ?? ''} required /></label>
    {['aceptadas', 'rechazadas', 'pendientes'].map(name => <label key={name}>{name === 'pendientes' ? 'Pendientes de revisión' : name[0].toUpperCase() + name.slice(1)}
      <input name={name} type="number" min="0" step="any" defaultValue={previous?.[name] ?? ''} required /></label>)}
  </>;
}

function ReportDialog({ order, progress, operations, shifts, kind, close, onChanged, userId }) {
  const isGlobal = kind === 'global';
  const storageKey = `optifactory:reporte:${userId}:${order.id}:${kind}`;
  const saved = JSON.parse(sessionStorage.getItem(storageKey) || 'null');
  const previous = saved ? JSON.parse(saved.signature) : null;
  return <FormDialog title={isGlobal ? 'Reportar resultado acumulado' : 'Registrar avance por operación'} close={close}
    submitLabel="Guardar reporte" onSave={async form => {
      const amounts = { aceptadas: form.get('aceptadas'), rechazadas: form.get('rechazadas'), pendientes: form.get('pendientes') };
      const body = isGlobal ? { ...amounts, procesadas: form.get('total'), turnoId: form.get('turnoId'),
        revisionAnterior: previous?.revisionAnterior ?? progress.revision,
        ultimaCorreccionIdEsperada: previous ? previous.ultimaCorreccionIdEsperada : (progress.ultimaCorreccionId ?? null),
        resultadoFinal: form.get('resultadoFinal') === 'on', descripcion: form.get('descripcion') }
        : { ...amounts, total: form.get('total'), operacionOrdenId: form.get('operacionOrdenId'),
          lineaId: previous?.lineaId ?? order.lineaId, turnoId: form.get('turnoId') };
      const signature = JSON.stringify(body);
      const pending = JSON.parse(sessionStorage.getItem(storageKey) || 'null');
      if (pending && pending.signature !== signature) {
        throw new Error('El resultado anterior no se confirmó. Volvé a intentar con los mismos datos antes de modificarlos.');
      }
      const attempt = pending ?? { signature, key: crypto.randomUUID() };
      sessionStorage.setItem(storageKey, JSON.stringify(attempt));
      try {
        await post(isGlobal ? `ordenes-produccion/${order.id}/avance/reportes` : 'registros-produccion',
          { ...body, claveOperacion: attempt.key });
        sessionStorage.removeItem(storageKey);
      } catch (error) {
        if (error.status && error.status >= 400 && error.status < 500 && error.status !== 401) sessionStorage.removeItem(storageKey);
        throw error;
      }
    }} onSaved={() => { close(); onChanged(); }}>
    {!isGlobal && <Select name="operacionOrdenId" label="Operación" required
      defaultValue={previous?.operacionOrdenId ?? ''} options={operations.map(o => [o.id, `Operación ${o.secuencia ?? o.id}`])} />}
    <Select name="turnoId" label="Turno" required defaultValue={previous?.turnoId ?? ''} options={shifts.map(t => [t.id, t.nombre])} />
    <Quantities global={isGlobal} previous={previous} />
    {isGlobal && <><label>Descripción<textarea name="descripcion" required maxLength={2000} rows={3} defaultValue={previous?.descripcion ?? ''} /></label>
      {order.estado === 'FINALIZADA' ? <><input type="hidden" name="resultadoFinal" value="on" /><p>Este reporte confirmará el resultado final.</p></>
        : <label><input type="checkbox" name="resultadoFinal" defaultChecked={previous?.resultadoFinal} /> Confirmar como resultado final</label>}</>}
  </FormDialog>;
}

export function OrderReporting({ order, session, onChanged }) {
  const [action, setAction] = useState(null);
  const load = useCallback(async signal => {
    const [progress, operations, shifts, catalog] = await Promise.all([
      api(`/api/v1/ordenes-produccion/${order.id}/avance`, { signal }),
      collection('operaciones-orden', signal, { ordenId: order.id }), collection('turnos', signal),
      session?.roles.includes('SUPERVISION_PRODUCCION') && order.versionId
        ? collection('operaciones-producto', signal, { versionId: order.versionId }) : Promise.resolve([]),
    ]);
    return { progress, operations, shifts, catalog };
  }, [order.id, order.versionId, session]);
  const request = useRequest(load);
  if (!session?.roles.includes('OPERACION') && !session?.roles.includes('SUPERVISION_PRODUCCION')) return null;
  return <Panel title="Registro de producción">
    <Query request={request}>{({ progress, operations, shifts, catalog }) => <>
      {session.roles.includes('SUPERVISION_PRODUCCION') && order.lineaId && ['BORRADOR', 'PROGRAMADA', 'EN_PRODUCCION'].includes(order.estado) &&
        <AddOperation order={order} operations={operations} catalog={catalog} onChanged={onChanged} />}
      {session.roles.includes('SUPERVISION_PRODUCCION') && progress.estado === 'SIN_OPERACION' &&
        <FormDialogButton order={order} operations={operations} onChanged={onChanged} />}
      {session.roles.includes('OPERACION') && ((progress.estado !== 'CONFIRMADO' && order.estado === 'EN_PRODUCCION') || sessionStorage.getItem(`optifactory:reporte:${session.usuarioId}:${order.id}:operation`)) &&
        <button onClick={() => setAction('operation')}>Registrar avance por operación</button>}
      {session.roles.includes('OPERACION') && ((progress.estado !== 'SIN_OPERACION' && progress.estado !== 'CONFIRMADO'
        && ['EN_PRODUCCION', 'FINALIZADA'].includes(order.estado)) || sessionStorage.getItem(`optifactory:reporte:${session.usuarioId}:${order.id}:global`)) &&
        <button onClick={() => setAction('global')}>Reportar resultado acumulado</button>}
      {action && <ReportDialog order={order} progress={progress} operations={operations} shifts={shifts}
        kind={action} userId={session.usuarioId} close={() => setAction(null)} onChanged={onChanged} />}
    </>}</Query>
  </Panel>;
}

function AddOperation({ order, operations, catalog, onChanged }) {
  const [open, setOpen] = useState(false);
  const available = catalog.filter(item => !operations.some(operation => operation.operacionProductoId === item.id));
  if (!available.length) return null;
  return <>
    <button onClick={() => setOpen(true)}>Agregar operación a la orden</button>
    {open && <FormDialog title="Agregar operación" close={() => setOpen(false)} onSave={form => {
      const selected = available.find(item => item.id === form.get('operacionProductoId'));
      return post('operaciones-orden', { ordenId: order.id, operacionProductoId: selected.id, secuencia: selected.secuencia });
    }} onSaved={() => { setOpen(false); onChanged(); }}>
      <Select name="operacionProductoId" label="Operación del producto" required
        options={available.map(item => [item.id, `${item.secuencia ?? ''} ${item.nombre ?? item.id}`])} />
    </FormDialog>}
  </>;
}

function FormDialogButton({ order, operations, onChanged }) {
  const [open, setOpen] = useState(false);
  return <>
    <p>Seleccioná la operación que se usará para consolidar el resultado de la orden.</p>
    <button disabled={!operations.length} onClick={() => setOpen(true)}>Seleccionar operación de consolidación</button>
    {open && <FormDialog title="Operación de consolidación" close={() => setOpen(false)}
      onSave={form => put(`ordenes-produccion/${order.id}/operacion-consolidacion`, { operacionOrdenId: form.get('operacionOrdenId') })}
      onSaved={() => { setOpen(false); onChanged(); }}>
      <Select name="operacionOrdenId" label="Operación" required options={operations.map(o => [o.id, `Operación ${o.secuencia ?? o.id}`])} />
    </FormDialog>}
  </>;
}
