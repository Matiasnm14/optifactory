import assert from 'node:assert/strict';
import test from 'node:test';
import { renderToStaticMarkup as render } from 'react-dom/server';
import { accessibleCatalogs, CatalogList, Catalogs } from './catalogs.jsx';
import { CatalogDialog, catalogPayload } from './catalog-forms.jsx';

const inventory = { roles: ['INVENTARIO'] };
const supervisor = { roles: ['SUPERVISION_PRODUCCION'] };
const all = accessibleCatalogs({ roles: [...inventory.roles, ...supervisor.roles] });
const form = fields => new URLSearchParams(fields);

test('separa las vistas por rol y bloquea el acceso directo a una pestaña no autorizada', () => {
  assert.deepEqual(accessibleCatalogs(inventory).map(c => c.key), ['proveedores', 'articulos', 'lotes']);
  assert.deepEqual(accessibleCatalogs(supervisor).map(c => c.key), ['productos', 'versiones-producto']);
  assert.deepEqual(accessibleCatalogs({ roles: ['OPERACION'] }), []);
  const html = render(<Catalogs id="proveedores" session={supervisor} />);
  assert.match(html, /no está disponible/);
  assert.doesNotMatch(html, /Nuevo proveedor/);
});

test('las cinco vistas muestran datos, paginación y formularios de alta', () => {
  const data = { productos: [], articulos: [], areas: [] };
  const refs = { productos: new Map(), articulos: new Map(), areas: new Map(), counts: new Map() };
  const rows = Array.from({ length: 16 }, (_, i) => ({ id: String(i), codigo: 'ABC' + i, productoId: 'Producto', version: i + 1 }));
  for (const catalog of all) {
    const html = render(<CatalogList catalog={catalog} rows={rows} refs={refs} />);
    assert.match(html, /Página 1 de 2/);
    assert.equal(html.match(/>Editar</g).length, 15);
    const dialog = render(<CatalogDialog resource={catalog.key} item={{}} data={data} />);
    assert.ok(dialog.includes(catalog.create));
  }
});

test('proveedores y artículos conservan los estados seleccionados y validan texto', () => {
  const values = { codigo: ' P1 ', nombre: 'Proveedor local' };
  assert.deepEqual(catalogPayload('proveedores', form(values)), { ...values, codigo: 'P1', activo: false, contacto: null });
  assert.throws(() => catalogPayload('proveedores', form({ ...values, nombre: '  ' })), /obligatorios/);
  const article = catalogPayload('articulos', form({ ...values, unidad: 'kg', categoria: 'INSUMO', activo: 'on', requiereLote: 'on' }));
  assert.equal(article.requiereLote, true);
  assert.equal(article.activo, true);
});

test('lote producido conserva el origen, lote de recepción requiere área y valida fechas', () => {
  const fields = { codigo: 'L', fecha: '2026-12-10', articuloId: 'a' };
  const produced = catalogPayload('lotes', form(fields), { articuloId: 'a', operacionOrigenId: 'op', areaId: 'area' });
  assert.equal(produced.operacionOrigenId, 'op');
  assert.equal(produced.areaId, null);
  assert.throws(() => catalogPayload('lotes', form(fields), {}), /obligatorios/);
  assert.throws(() => catalogPayload('lotes', form({ ...fields, vencimiento: '2026-12-09' }), {}), /vencimiento/);
  assert.equal(catalogPayload('lotes', form({ ...fields, areaId: 'area' }), {}).areaId, 'area');
});

test('editar el vencimiento de un lote histórico permite conservar el artículo nulo', () => {
  const item = { id: 'l', articuloId: null, operacionOrigenId: 'op', areaId: 'area', codigo: 'L' };
  const html = render(<CatalogDialog resource="lotes" item={item} data={{ articulos: [] }} />);
  assert.match(html, /Conservar sin artículo/);
  assert.doesNotMatch(html, /<select[^>]*required/);
  const fields = form({ codigo: 'L', articuloId: '', vencimiento: '2027-06-30' });
  assert.deepEqual(catalogPayload('lotes', fields, item), {
    codigo: 'L', fecha: null, vencimiento: '2027-06-30', articuloId: null, operacionOrigenId: 'op', areaId: null,
  });
  fields.set('areaId', 'area');
  assert.throws(() => catalogPayload('lotes', fields, {}), /obligatorios/);
  fields.set('articuloId', 'otro');
  assert.equal(catalogPayload('lotes', fields, { ...item, articuloId: 'original' }).articuloId, 'original');
});

test('producto, versión y operación mantienen referencias y autor original al editar', () => {
  assert.equal(catalogPayload('productos', form({ codigo: 'P', nombre: 'Pan', unidad: 'kg', articuloId: 'a' })).articuloId, 'a');
  const old = { id: 'v', productoId: 'p', creadoPor: 'u', creadoEn: '2026-01-01T00:00:00Z' };
  const { id, ...metadata } = old;
  assert.deepEqual(catalogPayload('versiones-producto', form({ version: '2' }), old, 'otro'), { ...metadata, version: 2 });
  assert.deepEqual(catalogPayload('operaciones-producto', form({ nombre: 'Mezcla', secuencia: '1' }), { versionId: id }),
    { versionId: 'v', nombre: 'Mezcla', secuencia: 1 });
});
