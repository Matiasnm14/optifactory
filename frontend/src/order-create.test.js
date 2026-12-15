import assert from 'node:assert/strict';
import { test } from 'node:test';
import { orderCreationOptions, saveNewOrder } from './order-create.js';

test('selecciona versiones de productos activos y áreas activas del catálogo', () => {
  const options = orderCreationOptions({
    productos: [
      { id: 'activo', codigo: 'P-01', nombre: 'Producto de prueba', activo: true, unidad: 'kg' },
      { id: 'homonimo', codigo: 'P-02', nombre: 'Producto de prueba', activo: true, unidad: 'kg' },
      { id: 'sin-codigo', nombre: 'Producto de prueba', activo: true, unidad: 'kg' },
      { id: 'inactivo', nombre: 'Producto inactivo', activo: false },
      { id: 'sin-estado', nombre: 'Producto sin estado' },
    ],
    'versiones-producto': [
      { id: 'visible', productoId: 'activo', version: 2 },
      { id: 'otra', productoId: 'homonimo', version: 2 },
      { id: 'historica', productoId: 'sin-codigo', version: 2 },
      { id: 'obsoleta', productoId: 'inactivo' },
      { id: 'desconocida', productoId: 'sin-estado' },
      { id: 'ausente', productoId: 'otro' },
    ],
    areas: [{ id: 'a1', nombre: 'Área activa', activo: true }, { id: 'a2', activo: false }, { id: 'a3' }],
  });
  assert.deepEqual(options, {
    versions: [
      { id: 'visible', label: 'Producto de prueba · P-01 · v2', unit: 'kg' },
      { id: 'otra', label: 'Producto de prueba · P-02 · v2', unit: 'kg' },
      { id: 'historica', label: 'Producto de prueba · sin-codigo · v2', unit: 'kg' },
    ],
    areas: [['a1', 'Área activa']],
    catalogAvailable: true,
  });
});

test('distingue un catálogo no disponible de un catálogo vacío', () => {
  assert.deepEqual(orderCreationOptions({ productos: null, 'versiones-producto': [], areas: [] }),
    { versions: [], areas: [], catalogAvailable: false });
  assert.deepEqual(orderCreationOptions({ productos: [], 'versiones-producto': [], areas: [] }),
    { versions: [], areas: [], catalogAvailable: true });
});

test('rechaza cantidades inválidas antes de enviar una solicitud', t => {
  const fetch = t.mock.method(globalThis, 'fetch', () => assert.fail('Solicitud inesperada'));
  for (const quantity of ['', '0', '0,000', '-1', '1,2.3', '1 234', '1e3', 'NaN']) {
    const form = new FormData();
    form.set('quantity', quantity);
    assert.throws(() => saveNewOrder(form), /cantidad objetivo mayor que cero/);
  }
  assert.equal(fetch.mock.callCount(), 0);
});

test('envía el decimal sin pérdida de precisión con CSRF y devuelve el borrador guardado', async t => {
  const created = { id: '00000000-0000-0000-0000-000000000010', codigo: 'OP-000010', estado: 'BORRADOR' };
  const fetch = t.mock.method(globalThis, 'fetch', async (path, options) => {
    if (path === '/api/v1/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prueba' });
    assert.equal(path, '/api/v1/ordenes-produccion');
    assert.equal(options.method, 'POST');
    assert.equal(options.headers['X-CSRF-TOKEN'], 'prueba');
    assert.deepEqual(JSON.parse(options.body), {
      versionId: 'v1', areaId: 'a1', cantidadObjetivo: '0.0001234567890123456789', fechaObjetivo: '2026-12-15',
    });
    return Response.json(created, { status: 201 });
  });
  const form = new FormData();
  form.set('version', 'v1');
  form.set('area', 'a1');
  form.set('quantity', '0,0001234567890123456789');
  form.set('date', '2026-12-15');
  assert.deepEqual(await saveNewOrder(form), created);
  assert.equal(fetch.mock.callCount(), 2);
});
