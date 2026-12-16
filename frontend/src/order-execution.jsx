import { useCallback, useState } from 'react';
import { api, post, useRequest } from './api.js';
import { FormDialog, Notice, Panel, Query } from './ui.jsx';

const actions = { PROGRAMADA: ['iniciar', 'Iniciar producción'], EN_PRODUCCION: ['pausar', 'Pausar producción'],
  PAUSADA: ['reanudar', 'Reanudar producción'] };

export function OrderExecution({ order, session, onChanged }) {
  const load = useCallback(signal => api(`/api/v1/ordenes-produccion/${order.id}/ejecucion`, { signal }), [order.id]);
  const request = useRequest(load);
  const [action, setAction] = useState(null);
  const [shared, setShared] = useState(null);
  const [error, setError] = useState(null);
  const canOperate = session?.roles.includes('OPERACION');
  const canSupervise = session?.roles.includes('SUPERVISION_PRODUCCION');
  return <Panel title="Ejecución de la orden">
    <Query request={request}>{execution => {
      const transition = canOperate && execution.estado === order.estado && actions[execution.estado];
      const finalizable = canSupervise && ['EN_PRODUCCION', 'PAUSADA'].includes(execution.estado) && execution.estado === order.estado;
      return <>
        <p>Estado actual {execution.estado}</p>
        {execution.ultimaPausa?.motivo && <p>Última pausa {execution.ultimaPausa.motivo}</p>}
        {error && <Notice error={error} retry={() => { setError(null); request.refresh(); onChanged(); }} />}
        {transition && <button onClick={() => { setShared(null); setAction(transition[0]); }}>{transition[1]}</button>}
        {finalizable && <button onClick={() => { setShared(null); setAction('finalizar'); }}>Finalizar producción</button>}
        {action && <FormDialog title={{ iniciar: 'Iniciar producción', pausar: 'Pausar producción',
          reanudar: 'Reanudar producción', finalizar: 'Finalizar producción' }[action]} close={() => setAction(null)}
          submitLabel="Confirmar" onSave={async form => {
            const headers = { 'X-Revision-Ejecucion': String(execution.revisionEjecucion) };
            if (shared) headers['X-Confirmar-Linea-Compartida'] = shared;
            try {
              await post(`ordenes-produccion/${order.id}/${action}`,
                action === 'pausar' || (action === 'finalizar' && execution.estado === 'PAUSADA')
                  ? { motivo: form.get('motivo') } : {}, headers);
            } catch (problem) {
              if (problem.codigo === 'LINEA_COMPARTIDA_REQUIERE_CONFIRMACION' && problem.lineaId) {
                setShared(problem.lineaId);
                throw new Error('Hay otra orden en esta línea. Comprobá que la máquina esté libre antes de confirmar.');
              }
              if (problem.status === 409) setError(problem);
              throw problem;
            }
          }} onSaved={() => { setAction(null); onChanged(); }}>
          {shared && <p>Confirmás que comprobaste la disponibilidad de la máquina en la línea {shared}.</p>}
          {(action === 'pausar' || (action === 'finalizar' && execution.estado === 'PAUSADA')) &&
            <label>Motivo<textarea name="motivo" required maxLength={2000} rows={3} /></label>}
        </FormDialog>}
      </>;
    }}</Query>
  </Panel>;
}
