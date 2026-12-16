import { useCallback, useState } from 'react';
import { resources, useRequest } from './api.js';
import { CatalogDialog, itemName } from './catalog-forms.jsx';
import { lotLabel, normalize } from './metrics.js';
import { Badge, Empty, Heading, Icon, Panel, Query, Table } from './ui.jsx';

const inventory = 'INVENTARIO';
const supervision = 'SUPERVISION_PRODUCCION';
const versions = 'versiones-producto';
const operations = 'operaciones-producto';
const catalogs = [
  { key: 'proveedores', label: 'Proveedores', role: inventory, create: 'Nuevo proveedor',
    description: 'Contactos y proveedores disponibles para las recepciones.',
    headers: ['Código', 'Proveedor', 'Contacto'], cells: row => [row.codigo, row.nombre, row.contacto] },
  { key: 'articulos', label: 'Artículos', role: inventory, create: 'Nuevo artículo',
    description: 'Materiales, unidades de medida y control por lote.',
    headers: ['Código', 'Artículo', 'Categoría', 'Unidad', 'Requiere lote'],
    cells: row => [row.codigo, row.nombre, row.categoria, row.unidad, row.requiereLote ? 'Sí' : 'No'] },
  { key: 'lotes', label: 'Lotes', role: inventory, create: 'Nuevo lote', related: ['articulos', 'areas'],
    description: 'Lotes de inventario y de producción visibles en tus áreas.',
    headers: ['Lote', 'Artículo', 'Área', 'Fecha', 'Vencimiento'],
    cells: (row, refs) => [lotLabel({ ...row, duplicado: refs.duplicates?.has(row.codigo?.trim()) }), refs.articulos.get(row.articuloId) || row.articuloId,
      refs.areas.get(row.areaId) || row.areaId, row.fecha, row.vencimiento] },
  { key: 'productos', label: 'Productos', role: supervision, create: 'Nuevo producto', related: ['articulos'],
    description: 'Productos de fabricación y su vínculo con el inventario.',
    headers: ['Código', 'Producto', 'Unidad', 'Artículo de inventario'],
    cells: (row, refs) => [row.codigo, row.nombre, row.unidad, refs.articulos.get(row.articuloId) || row.articuloId] },
  { key: versions, label: 'Versiones', role: supervision, create: 'Nueva versión', related: ['productos', operations],
    description: 'Versiones de producto y secuencia de operaciones para las órdenes de producción.',
    headers: ['Producto', 'Versión', 'Operaciones'],
    cells: (row, refs) => [refs.productos.get(row.productoId) || row.productoId, row.version, refs.counts.get(row.id) ?? 0] },
];

export function accessibleCatalogs(session) {
  return catalogs.filter(catalog => session?.roles.includes(catalog.role));
}

export function Catalogs({ id, session }) {
  const available = accessibleCatalogs(session);
  const current = id ? available.find(c => c.key === id) : available[0];
  if (!session) return <p role="status">Consultando permisos…</p>;
  return <>
    <nav className="catalog-links" aria-label="Catálogos">
      {available.map(c => <a key={c.key} href={'#catalogos/' + c.key}
        aria-current={current === c ? 'page' : undefined}>{c.label}</a>)}
    </nav>
    {current ? <Catalog key={current.key} catalog={current} session={session} /> :
      <Empty>Este catálogo no está disponible para tu cuenta.</Empty>}
  </>;
}

function Catalog({ catalog, session }) {
  const { key, label, description, related = [] } = catalog;
  const load = useCallback(signal => resources([catalog.key, ...(catalog.related ?? [])], [], signal), [catalog]);
  const request = useRequest(load);
  const [dialog, setDialog] = useState(null);
  const [message, setMessage] = useState('');
  const [selected, setSelected] = useState(null);
  const open = (item = {}, resource = key) => {
    setMessage('');
    setDialog({ resource, item });
  };
  function saved(result) {
    if (dialog.resource === versions) setSelected(result.id);
    setMessage('Cambios guardados correctamente.');
    setDialog(null);
    request.refresh();
  }
  return <>
    <Heading title={label} description={description} action={request.data &&
      <button className="primary" disabled={request.pending} onClick={() => open()}><Icon name="plus" /> {catalog.create}</button>} />
    {message && <p className="success" role="status">{message}</p>}
    <Query request={request}>{data => {
      const version = data[versions]?.find(v => v.id === selected);
      const refs = Object.fromEntries(related.filter(k => k !== operations)
        .map(k => [k, new Map(data[k].map(row => [row.id, itemName(row)]))]));
      if (key === 'lotes') {
        const codes = new Set();
        refs.duplicates = new Set();
        for (const lot of data.lotes) {
          const code = lot.codigo?.trim();
          if (codes.has(code)) refs.duplicates.add(code);
          codes.add(code);
        }
      }
      if (key === versions) {
        refs.counts = new Map();
        for (const op of data[operations]) refs.counts.set(op.versionId, (refs.counts.get(op.versionId) ?? 0) + 1);
      }
      return <>
        <CatalogList catalog={catalog} rows={data[key]} refs={refs} edit={open} select={setSelected}
          refresh={request.refresh} pending={request.pending} selected={selected} />
        {version && <OperationList version={version} product={refs.productos.get(version.productoId)}
          rows={data[operations].filter(op => op.versionId === version.id)} open={open} />}
        {dialog && <CatalogDialog {...dialog} data={data} session={session} close={() => setDialog(null)} saved={saved} />}
      </>;
    }}</Query>
  </>;
}

const size = 15;

export function CatalogList({ catalog, rows, refs, edit, select, refresh, pending, selected }) {
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const activeFilter = !['lotes', versions].includes(catalog.key);
  const term = normalize(query);
  const matches = rows.map(row => ({ row, cells: catalog.cells(row, refs) }))
    .filter(({ row, cells }) => (!status || String(row.activo) === status) && normalize(cells.join(' ')).includes(term))
    .sort((a, b) => String(a.cells[0]).localeCompare(String(b.cells[0]), 'es', { numeric: true }) ||
      (b.row.version ?? 0) - (a.row.version ?? 0));
  const pages = Math.ceil(matches.length / size);
  const current = Math.min(page, Math.max(0, pages - 1));
  return <Panel title={catalog.label} className="catalog-list" meta={<button onClick={refresh} disabled={pending}>
    <Icon name="refresh" /> Actualizar</button>}>
    <div className="filter-bar">
      <label>Buscar en {catalog.label.toLowerCase()}<input type="search" value={query} onChange={e => {
        setQuery(e.target.value); setPage(0);
      }} /></label>
      {activeFilter && <label>Estado<select value={status} onChange={e => { setStatus(e.target.value); setPage(0); }}>
        <option value="">Todos</option><option value="true">Activos</option><option value="false">Inactivos</option>
      </select></label>}
    </div>
    <Table caption={catalog.label} headers={[...catalog.headers, ...(activeFilter ? ['Estado'] : []), 'Acciones']}
      rows={matches.slice(current * size, (current + 1) * size)}
      empty={rows.length ? 'No hay coincidencias para estos filtros.' : 'No hay registros disponibles.'}
      row={({ row, cells }) => <tr key={row.id}>
        {cells.map((value, i) => <td key={catalog.headers[i]} data-label={catalog.headers[i]}>{value ?? '—'}</td>)}
        {activeFilter && <td data-label="Estado"><Badge tone={row.activo ? 'green' : 'neutral'}>{row.activo ? 'Activo' : 'Inactivo'}</Badge></td>}
        <td><button onClick={() => edit(row)} disabled={pending}>Editar</button>
          {catalog.key === versions && <button aria-expanded={selected === row.id}
            onClick={() => select(selected === row.id ? null : row.id)}>{selected === row.id ? 'Ocultar' : 'Ver operaciones'}</button>}</td>
      </tr>} />
    <footer className="list-footer"><span className="muted">{matches.length} de {rows.length} registros</span>
      {pages > 1 && <div className="pagination">
        <button disabled={!current} onClick={() => setPage(current - 1)}>Anterior</button>
        <span>Página {current + 1} de {pages}</span>
        <button disabled={current + 1 >= pages} onClick={() => setPage(current + 1)}>Siguiente</button>
      </div>}
    </footer>
  </Panel>;
}

function OperationList({ version, product, rows, open }) {
  return <Panel className="catalog-list" title={(product || version.productoId) + ' · v' + version.version}
    meta={<button onClick={() => open({ versionId: version.id }, operations)}><Icon name="plus" /> Nueva operación</button>}>
    <Table caption="Operaciones de la versión" headers={['Secuencia', 'Operación', 'Acciones']}
      rows={rows.sort((a, b) => a.secuencia - b.secuencia)} empty="Esta versión aún no tiene operaciones."
      row={op => <tr key={op.id}><td data-label="Secuencia">{op.secuencia}</td><td data-label="Operación">{op.nombre}</td>
        <td><button onClick={() => open(op, operations)}>Editar</button></td></tr>} />
  </Panel>;
}
