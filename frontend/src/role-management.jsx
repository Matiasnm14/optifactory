import { useCallback, useState } from 'react';
import { post, resources, useRequest } from './api.js';
import { Heading, Panel, Query, Select, Table, FormDialog } from './ui.jsx';
import { showDate } from './metrics.js';

const load = signal => resources(['usuarios', 'roles', 'usuario-roles'], [], signal);

function ChangeRole({ selected, data, close, saved }) {
  const [uncertain, setUncertain] = useState(false);
  return <FormDialog title={selected ? 'Retirar rol' : 'Asignar rol'} close={close} onSaved={saved}
    submitDisabled={uncertain} submitLabel={selected ? 'Confirmar retiro' : 'Asignar rol'} onSave={async form => {
      try {
        return selected ? await post(`usuario-roles/${selected.id}/retiro`, {}) : await post('usuario-roles', {
          usuarioId: form.get('usuarioId'), rolId: form.get('rolId'),
        });
      } catch (error) {
        if (!error.status || error.status >= 500 || error.status === 401) {
          setUncertain(true);
          throw new Error('No se confirmó el resultado. Cerrá y consultá el historial antes de volver a intentar.');
        }
        throw error;
      }
    }}>
    {selected ? <p>Se retirará el rol de {data.usuarios.find(u => u.id === selected.usuarioId)?.nombre || selected.usuarioId}. El historial permanecerá registrado.</p> : <>
      <Select label="Usuario" name="usuarioId" required options={data.usuarios.filter(u => u.activo).map(u => [u.id, `${u.nombre || u.id} · ${u.referenciaAutenticacion || u.id}`])} />
      <Select label="Rol" name="rolId" required options={data.roles.map(r => [r.id, `${r.nombre || r.codigo} · ${r.codigo}`])} />
    </>}
  </FormDialog>;
}

export function RoleManagement({ session }) {
  const allowed = session?.roles.includes('ADMIN');
  if (!allowed) return <p>Tu cuenta no tiene acceso a la administración de roles.</p>;
  return <RoleManagementPage />;
}

function RoleManagementPage() {
  const request = useRequest(useCallback(load, []));
  const [dialog, setDialog] = useState(null);
  const [filter, setFilter] = useState('');
  const [message, setMessage] = useState('');
  return <><Heading title="Roles y permisos" description="Asignaciones e historial de roles de las cuentas." />
    {message && <p role="status">{message}</p>}
    <Query request={request}>{data => {
      const users = new Map(data.usuarios.map(u => [u.id, u]));
      const roles = new Map(data.roles.map(r => [r.id, r]));
      const rows = data['usuario-roles'].filter(a => `${users.get(a.usuarioId)?.nombre || ''} ${roles.get(a.rolId)?.codigo || ''} ${a.usuarioId || ''}`.toLowerCase().includes(filter.toLowerCase()));
      return <><Panel title="Asignaciones" meta={<button onClick={() => setDialog({})}>Asignar rol</button>}>
        <label>Buscar usuario o rol<input type="search" value={filter} onChange={e => setFilter(e.target.value)} /></label>
        <Table caption="Historial de roles" headers={['Usuario', 'Rol', 'Asignado', 'Retirado', 'Acción']} rows={rows} empty="No hay asignaciones para mostrar."
          row={a => <tr key={a.id}><td>{users.get(a.usuarioId)?.nombre || a.usuarioId || 'Sin usuario'}</td>
            <td>{roles.get(a.rolId)?.codigo || a.rolId || 'Sin rol'}</td><td>{showDate(a.asignadoEn)}<small>Por {a.asignadoPor || 'Sin dato'}</small></td>
            <td>{a.retiradoEn ? <>{showDate(a.retiradoEn)}<small>Por {a.retiradoPor || 'Sin dato'}</small></> : 'Vigente'}</td>
            <td>{!a.retiradoEn && a.usuarioId && a.rolId && <button onClick={() => setDialog(a)}>Retirar rol</button>}</td></tr>} />
      </Panel>{dialog && <ChangeRole selected={dialog.id ? dialog : null} data={data} close={() => { setDialog(null); request.refresh(); }}
        saved={() => { setDialog(null); setMessage('Asignación actualizada.'); request.refresh(); }} />}</>;
    }}</Query>
  </>;
}
