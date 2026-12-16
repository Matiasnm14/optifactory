import { useState } from 'react';
import { post, put } from './api.js';
import { FormDialog, Select } from './ui.jsx';

const titles = {
  proveedores: ['Nuevo proveedor', 'Editar proveedor'],
  articulos: ['Nuevo artículo', 'Editar artículo'],
  lotes: ['Nuevo lote', 'Editar lote'],
  productos: ['Nuevo producto', 'Editar producto'],
  'versiones-producto': ['Nueva versión', 'Editar versión'],
  'operaciones-producto': ['Nueva operación', 'Editar operación'],
};

export function catalogPayload(resource, form, item, userId) {
  const text = name => form.get(name)?.trim() || null;
  const required = name => {
    const value = text(name);
    if (!value) throw new Error('Completa los campos obligatorios sin dejar solo espacios.');
    return value;
  };
  if (resource === 'operaciones-producto') {
    return { versionId: item.versionId, nombre: required('nombre'), secuencia: Number(required('secuencia')) };
  }
  if (resource === 'versiones-producto') {
    return {
      productoId: item.productoId || required('productoId'), version: Number(required('version')),
      creadoPor: item.id ? item.creadoPor : userId, creadoEn: item.id ? item.creadoEn : new Date().toISOString(),
    };
  }
  if (resource === 'lotes') {
    const fecha = text('fecha');
    const vencimiento = text('vencimiento');
    if (fecha && vencimiento && vencimiento < fecha) throw new Error('El vencimiento no puede ser anterior a la fecha del lote.');
    const articuloId = item.articuloId ?? (item.id ? text('articuloId') : required('articuloId'));
    return { codigo: required('codigo'), articuloId, fecha, vencimiento,
      areaId: item.operacionOrigenId ? null : item.areaId || required('areaId'),
      operacionOrigenId: item.operacionOrigenId ?? null };
  }
  const common = { codigo: required('codigo'), nombre: required('nombre'), activo: form.has('activo') };
  if (resource === 'proveedores') return { ...common, contacto: text('contacto') };
  const unidad = required('unidad');
  if (resource === 'articulos') return { ...common, unidad, categoria: required('categoria'), requiereLote: form.has('requiereLote') };
  return { ...common, unidad, articuloId: text('articuloId') };
}

export function itemName(item) {
  return item && ([item.codigo, item.nombre].filter(Boolean).join(' · ') || item.id);
}

function options(rows, current) {
  const choices = rows.filter(row => row.activo || row.id === current).map(row => [row.id, itemName(row)]);
  if (current && !choices.some(([id]) => id === current)) choices.push([current, current]);
  return choices;
}

function Fields({ resource, item, data }) {
  const [date, setDate] = useState(item.fecha ?? '');
  if (resource === 'versiones-producto') return <>
    <Select name="productoId" label="Producto" required disabled={!!item.productoId}
      defaultValue={item.productoId ?? ''} options={options(data.productos, item.productoId)} />
    <label>Número de versión<input type="number" name="version" required min="1" max="2147483647" defaultValue={item.version} /></label>
  </>;
  if (resource === 'operaciones-producto') return <>
    <label>Nombre de la operación<input name="nombre" required defaultValue={item.nombre} /></label>
    <label>Secuencia<input name="secuencia" type="number" min="1" max="2147483647" required defaultValue={item.secuencia} /></label>
  </>;
  const code = <label>Código<input name="codigo" required defaultValue={item.codigo ?? ''} /></label>;
  if (resource === 'lotes') return <>
    {code}
    <Select name="articuloId" label="Artículo" required={!item.id} disabled={!!item.articuloId}
      placeholder={item.id && !item.articuloId ? 'Conservar sin artículo' : undefined}
      options={options(data.articulos.filter(a => a.requiereLote), item.articuloId)} defaultValue={item.articuloId ?? ''} />
    {item.operacionOrigenId ? <p>El lote conserva el área de su orden de producción.</p> :
      <Select name="areaId" label="Área" required disabled={!!item.areaId}
        options={options(data.areas, item.areaId)} defaultValue={item.areaId ?? ''} />}
    <label>Fecha del lote<input type="date" name="fecha" value={date} onChange={e => setDate(e.target.value)} /></label>
    <label>Vencimiento<input type="date" name="vencimiento" min={date || undefined} defaultValue={item.vencimiento ?? ''} /></label>
  </>;
  return <>
    {code}
    <label>Nombre<input name="nombre" required defaultValue={item.nombre ?? ''} /></label>
    {resource === 'proveedores' ? <label>Contacto (opcional)<input name="contacto" defaultValue={item.contacto ?? ''} /></label> : <>
      <label>Unidad de medida<input name="unidad" required defaultValue={item.unidad ?? ''} /></label>
      {resource === 'articulos' ? <>
        <label>Categoría<input name="categoria" required defaultValue={item.categoria ?? ''} /></label>
        <label className="check"><input name="requiereLote" type="checkbox" defaultChecked={item.requiereLote} /> Requiere lote</label>
      </> : <Select name="articuloId" label="Artículo de inventario (opcional)" placeholder="Sin vincular"
        options={options(data.articulos, item.articuloId)} defaultValue={item.articuloId ?? ''} />}
    </>}
    <label className="check"><input name="activo" type="checkbox" defaultChecked={item.id ? item.activo : true} /> Activo</label>
  </>;
}

export function CatalogDialog({ resource, item, data, session, close, saved }) {
  async function save(form) {
    const body = catalogPayload(resource, form, item, session.usuarioId);
    if (resource === 'versiones-producto' && data[resource].some(v =>
      v.id !== item.id && v.productoId === body.productoId && v.version === body.version)) {
      throw new Error('Ese número de versión ya existe para el producto.');
    }
    return item.id ? put(resource + '/' + item.id, body) : post(resource, body);
  }
  return <FormDialog title={titles[resource][item.id ? 1 : 0]} close={close} onSave={save} onSaved={saved}>
    <Fields resource={resource} item={item} data={data} />
  </FormDialog>;
}
