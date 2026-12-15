import { api } from './api.js';
import { formatPlannedQuantity } from './metrics.js';

const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;

async function catalogEntry(resource, id, signal) {
  if (!id) return null;
  try {
    return await api(`/api/v1/${resource}/${encodeURIComponent(id)}`, { signal });
  } catch (error) {
    if (error.status === 403 || error.status === 404) return null;
    throw error;
  }
}

const orderUrl = id => `/api/v1/ordenes-produccion/${encodeURIComponent(id)}`;

export async function loadOrder(id, signal) {
  if (!uuid.test(id)) {
    throw Object.assign(new Error('No se encontró la orden.'), { status: 404 });
  }
  return api(orderUrl(id), { signal });
}

export async function loadOrderCatalogs(versionId, areaId, signal) {
  const [version, area] = await Promise.all([
    catalogEntry('versiones-producto', versionId, signal),
    catalogEntry('areas', areaId, signal),
  ]);
  const product = await catalogEntry('productos', version?.productoId, signal);
  return { version, area, product };
}

export function loadOrderShift(id, signal) {
  return catalogEntry('turnos', id, signal);
}

export function loadOrderTimeZone(signal) {
  return api('/api/v1/ordenes-produccion/programacion/zona-horaria', { signal });
}

export function loadOrderProgress(id, signal) {
  return api(`${orderUrl(id)}/avance`, { signal });
}

export function formatOrderQuantity(value, unit) {
  const exactDecimal = typeof value === 'string' && /^-?\d+(?:\.\d+)?$/.test(value);
  if ((typeof value !== 'number' && typeof value !== 'string')
      || (typeof value === 'string' && value.trim() === '') || (!exactDecimal && !Number.isFinite(Number(value)))) return 'Sin datos';
  const quantity = formatPlannedQuantity(value);
  return unit ? `${quantity} ${unit}` : quantity;
}

export function formatOrderDate(value, formatter) {
  const time = Date.parse(value);
  return Number.isFinite(time) ? formatter.format(time) : 'Sin fecha';
}

export function loadOrderResourcePage(id, resource, page, signal) {
  const query = new URLSearchParams({ page, size: 20 });
  return api(`${orderUrl(id)}/${resource}?${query}`, { signal });
}
