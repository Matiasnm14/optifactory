export { formatearCantidadObjetivo as formatPlannedQuantity } from '../../optifacotry-api/src/main/resources/static/ordenes-produccion/comun.js';

export const labels = {
  OPERANDO: 'Operando', DISPONIBLE: 'Disponible', DETENIDA: 'Detenida', SIN_DATOS: 'Sin datos',
  EN_PRODUCCION: 'En producción', PAUSADA: 'En pausa', COMPLETADA: 'Completada',
  FINALIZADA: 'Finalizada', CERRADA: 'Cerrada', CANCELADA: 'Cancelada',
  PLANIFICADA: 'Planificada', NO_DISPONIBLE: 'No disponible', MANTENIMIENTO: 'Mantenimiento',
};

export const activeOrder = new Set(['EN_PRODUCCION', 'PAUSADA']);
export const completedOrder = new Set(['FINALIZADA', 'CERRADA', 'COMPLETADA']);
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
  return (data['ordenes-produccion'] ?? []).map(order => {
    const accumulated = data.orderProgress?.get(order.id);
    const accepted = accumulated?.estado === 'PARCIAL' || accumulated?.estado === 'CONFIRMADO'
      ? amount(accumulated.aceptadas) : null;
    const product = products.get(versions.get(order.versionId)?.productoId);
    return { ...order, product, accepted, progress: ratio(accepted, amount(order.cantidadObjetivo)) };
  });
}

export function totalsByUnit(orders) {
  return [...groupBy(orders.filter(order => order.cantidadObjetivoExacta != null
    ? !order.cantidadObjetivoExacta.startsWith('-') && /[1-9]/.test(order.cantidadObjetivoExacta)
    : amount(order.cantidadObjetivo) > 0)
    .map(order => ({ ...order, unit: order.product?.unidad ?? 'Sin unidad registrada' })), 'unit')]
    .sort(([a], [b]) => a.localeCompare(b, 'es'))
    .map(([unit, rows]) => {
      const target = sumPlannedQuantities(rows);
      const measured = rows.filter(row => row.progress != null);
      const accepted = measured.length ? sum(measured, 'accepted') : null;
      return { unit, target, accepted, complete: measured.length === rows.length,
        progress: ratio(accepted, sum(measured, 'cantidadObjetivo')) };
    });
}

const plainNumber = new Intl.NumberFormat('en-US', { useGrouping: false, maximumSignificantDigits: 21 });

function sumPlannedQuantities(rows) {
  const parts = rows.map(row => (row.cantidadObjetivoExacta ?? plainNumber.format(row.cantidadObjetivo)).split('.'));
  const scale = parts.reduce((max, [, fraction = '']) => Math.max(max, fraction.length), 0);
  const sum = parts.reduce((total, [integer, fraction = '']) => total + BigInt(integer + fraction.padEnd(scale, '0')), 0n);
  const digits = sum.toString().padStart(scale + 1, '0');
  return scale ? digits.slice(0, -scale) + '.' + digits.slice(-scale) : digits;
}

export function normalize(value) {
  return String(value ?? '').normalize('NFD').replace(/\p{Diacritic}/gu, '').toLocaleLowerCase('es').trim();
}

// Mismo criterio de contenido visible que TextoVisible en el servidor.
const visibleCharacter = /[^\p{Z}\p{C}\p{M}\u115F\u1160\u2800\u3164\uFFA0]/u;

export function lotLabel({ codigo, id, duplicado }) {
  const code = codigo?.trim();
  if (!code || !visibleCharacter.test(code)) return id;
  return duplicado ? code + ' · ' + id : code;
}
