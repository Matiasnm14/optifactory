import { useCallback } from 'react';
import { useRequest } from './api.js';
import { formatOrderQuantity, loadOrderProgress } from './order-detail.js';
import { Badge, Panel, Query } from './ui.jsx';

const resultStatus = {
  SIN_OPERACION: 'Sin operación de consolidación',
  SIN_REPORTES: 'Sin reportes',
  PARCIAL: 'Avance parcial',
  CONFIRMADO: 'Resultado confirmado',
};

export function ProductionQuantities({ progress, target, unit }) {
  const quantities = [
    ['Meta de unidades aceptadas', target ?? progress?.cantidadObjetivo],
    ['Procesadas', progress?.procesadas],
    ['Aceptadas', progress?.aceptadas],
    ['Rechazadas', progress?.rechazadas],
    ['Pendientes de revisión', progress?.pendientes],
    ['Aceptadas que faltan para la meta', progress?.aceptadasFaltantes],
  ];
  return <dl className="facts">
    {quantities.map(([label, value]) => <div key={label}>
      <dt>{label}</dt><dd>{formatOrderQuantity(value, unit)}</dd>
    </div>)}
  </dl>;
}

export function ProductionResult({ order, unit }) {
  const { id } = order;
  const request = useRequest(useCallback(signal => loadOrderProgress(id, signal), [id]));
  const progress = request.data;
  const target = order.cantidadObjetivoExacta ?? progress?.cantidadObjetivo ?? order.cantidadObjetivo;
  return <Panel title="Resultados de producción" className="order-detail-panel"
    meta={progress && <Badge tone={progress.estado === 'CONFIRMADO' ? 'green' : progress.estado === 'PARCIAL' ? 'amber' : 'neutral'}>
      {resultStatus[progress.estado] ?? 'Sin datos'}
    </Badge>}>
    {!progress && <dl className="facts"><div><dt>Meta de unidades aceptadas</dt><dd>{formatOrderQuantity(target, unit)}</dd></div></dl>}
    <Query request={request} forbiddenMessage="Sin acceso a esta sección.">{value =>
      <ProductionQuantities progress={value} target={target} unit={unit} />
    }</Query>
  </Panel>;
}
