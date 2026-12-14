export const labels = {
  OPERANDO: 'Operando', DISPONIBLE: 'Disponible', DETENIDA: 'Detenida', SIN_DATOS: 'Sin datos',
  EN_PRODUCCION: 'En producción', PAUSADA: 'En pausa', COMPLETADA: 'Completada',
  PLANIFICADA: 'Planificada', NO_DISPONIBLE: 'No disponible', MANTENIMIENTO: 'Mantenimiento',
};

export const activeOrder = new Set(['EN_PRODUCCION', 'PAUSADA']);
export const formatNumber = value => value == null ? '—' : new Intl.NumberFormat('es-BO', {
  maximumFractionDigits: 3,
}).format(value);
export const formatPercent = value => value == null ? '—' : `${formatNumber(Math.round(value * 10) / 10)} %`;
export const dateTime = new Intl.DateTimeFormat('es-BO', { dateStyle: 'medium', timeStyle: 'short' });
export const shortDate = new Intl.DateTimeFormat('es-BO', { month: 'short', day: 'numeric' });
export const fullDate = new Intl.DateTimeFormat('es-BO', { dateStyle: 'full' });
export const showDate = value => value ? dateTime.format(new Date(value)) : 'Sin registro';
export function stateLabel(value) {
  if (!value) return 'Sin datos';
  const fallback = value.replaceAll('_', ' ').toLocaleLowerCase('es');
  return labels[value] || fallback.charAt(0).toLocaleUpperCase('es') + fallback.slice(1);
}
export const amount = value => value != null && value !== '' && Number.isFinite(Number(value)) ? Number(value) : null;
export const byId = rows => new Map((rows ?? []).map(row => [row.id, row]));
export const sum = (rows, field) => rows.reduce((total, row) => total + (amount(row[field]) ?? 0), 0);
export const ratio = (actual, target) => actual != null && target > 0 ? actual / target * 100 : null;

export function groupBy(rows, field) {
  const groups = new Map();
  for (const row of rows ?? []) {
    const group = groups.get(row[field]) || [];
    group.push(row);
    groups.set(row[field], group);
  }
  return groups;
}

export function orderMetrics(data) {
  const versions = byId(data['versiones-producto']);
  const products = byId(data.productos);
  const operations = groupBy(data['operaciones-orden'], 'ordenId');
  const records = groupBy(data['registros-produccion'], 'operacionOrdenId');
  const corrections = groupBy(data['correcciones-produccion'], 'registroId');
  return (data['ordenes-produccion'] ?? []).map(order => {
    // Only output from the final operation counts towards the order total.
    const last = (operations.get(order.id) || []).filter(item => item.secuencia != null)
      .sort((a, b) => b.secuencia - a.secuencia)[0];
    const observations = records.get(last?.id) || [];
    const measured = observations.map(record => {
      const changes = (corrections.get(record.id) || []).filter(item => item.valoresNuevos?.aceptadas != null);
      const latest = [...changes].sort((a, b) => Date.parse(b.corregidoEn) - Date.parse(a.corregidoEn))[0];
      return amount(latest?.valoresNuevos?.aceptadas ?? record.aceptadas);
    }).filter(value => value != null);
    const accumulated = data.orderProgress?.get(order.id);
    const legacy = measured.length ? measured.reduce((total, value) => total + value, 0) : null;
    const accepted = !accumulated || accumulated.estado === 'SIN_OPERACION' ? legacy
      : accumulated.estado === 'SIN_REPORTES' ? null : amount(accumulated.aceptadas);
    const product = products.get(versions.get(order.versionId)?.productoId);
    return { ...order, product, accepted, progress: ratio(accepted, amount(order.cantidadObjetivo)) };
  });
}

export function totalsByUnit(orders) {
  return [...groupBy(orders.filter(order => amount(order.cantidadObjetivo) > 0)
    .map(order => ({ ...order, unit: order.product?.unidad ?? 'Sin unidad registrada' })), 'unit')]
    .sort(([a], [b]) => a.localeCompare(b, 'es'))
    .map(([unit, rows]) => {
      const target = sum(rows, 'cantidadObjetivo');
      const measured = rows.filter(row => row.progress != null);
      const accepted = measured.length ? sum(measured, 'accepted') : null;
      return { unit, target, accepted, complete: measured.length === rows.length,
        progress: ratio(accepted, sum(measured, 'cantidadObjetivo')) };
    });
}

export function normalize(value) {
  return String(value ?? '').normalize('NFD').replace(/\p{Diacritic}/gu, '').toLocaleLowerCase('es').trim();
}
