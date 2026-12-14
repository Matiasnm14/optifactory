import { api } from './api.js';
import { formatNumber } from './metrics.js';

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

export async function loadOrderDetail(id, signal) {
  if (!uuid.test(id)) {
    throw Object.assign(new Error('No se encontró la orden.'), { status: 404 });
  }
  const url = `/api/v1/ordenes-produccion/${id}`;
  const order = await api(url, { signal });
  const [progress, version, area, shift, zone] = await Promise.all([
    api(`${url}/avance`, { signal }),
    catalogEntry('versiones-producto', order.versionId, signal),
    catalogEntry('areas', order.areaId, signal),
    catalogEntry('turnos', order.turnoId, signal),
    api('/api/v1/ordenes-produccion/programacion/zona-horaria', { signal }),
  ]);
  const product = await catalogEntry('productos', version?.productoId, signal);
  return { order, progress, version, area, shift, product, timeZone: zone?.zonaHoraria ?? 'UTC' };
}

export function formatOrderQuantity(value, unit) {
  if (value == null) return 'Sin datos';
  return unit ? `${formatNumber(value)} ${unit}` : formatNumber(value);
}

export function loadOrderResourcePage(id, resource, page, signal) {
  const query = new URLSearchParams({ page, size: 20 });
  return api(`/api/v1/ordenes-produccion/${encodeURIComponent(id)}/${resource}?${query}`, { signal });
}
