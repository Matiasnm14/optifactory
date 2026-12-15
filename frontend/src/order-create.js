import { post } from './api.js';

export function orderCreationOptions({ productos, 'versiones-producto': versions, areas }) {
  const activeProducts = new Map((productos ?? []).filter(product => product.activo === true)
    .map(product => [product.id, product]));
  return {
    versions: (versions ?? []).filter(version => activeProducts.has(version.productoId)).map(version => {
      const product = activeProducts.get(version.productoId);
      return {
        id: version.id,
        label: `${product.nombre?.trim() || 'Producto'} · ${product.codigo?.trim() || product.id} · v${version.version ?? '—'}`,
        unit: product.unidad,
      };
    }),
    areas: (areas ?? []).filter(area => area.activo === true).map(area => [area.id, area.nombre]),
    catalogAvailable: Array.isArray(productos) && Array.isArray(versions) && Array.isArray(areas),
  };
}

export function saveNewOrder(form) {
  const quantity = form.get('quantity').trim().replace(',', '.').replace(/^\./, '0.');
  if (!/^\d+(?:\.\d+)?$/.test(quantity) || !/[1-9]/.test(quantity)) {
    throw new Error('Ingresá una cantidad objetivo mayor que cero en formato decimal.');
  }
  return post('ordenes-produccion', {
    versionId: form.get('version'),
    areaId: form.get('area'),
    cantidadObjetivo: quantity,
    fechaObjetivo: form.get('date'),
  });
}
