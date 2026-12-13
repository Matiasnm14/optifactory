import {codigoDe, conContexto, datosDe, esUuid, filtrosDe, paginaDe, rutaListado} from './comun.js';

const id = window.location.pathname.split('/').filter(Boolean).at(-1);
const contexto = new URLSearchParams(window.location.search);
const detalle = document.getElementById('detalle');
const titulo = document.getElementById('titulo');
const aviso = document.getElementById('aviso');
const datos = document.getElementById('datos');
const reintentar = document.getElementById('reintentar');
document.getElementById('volver').href = conContexto(rutaListado, filtrosDe(contexto), paginaDe(contexto));

function mostrarError(mensaje, puedeReintentar = false) {
  aviso.textContent = mensaje;
  aviso.hidden = false;
  aviso.dataset.error = 'true';
  reintentar.hidden = !puedeReintentar;
}

function mostrarOrden(orden) {
  titulo.textContent = `Orden ${codigoDe(orden)}`;
  document.title = `${titulo.textContent} · Optifactory`;
  for (const [campo, valor] of datosDe(orden)) {
    const bloque = document.createElement('div');
    const etiqueta = document.createElement('dt');
    const dato = document.createElement('dd');
    etiqueta.textContent = campo;
    dato.textContent = valor;
    bloque.append(etiqueta, dato);
    datos.append(bloque);
  }
  datos.hidden = false;
  aviso.hidden = true;
}

async function cargar() {
  detalle.setAttribute('aria-busy', 'true');
  aviso.textContent = 'Cargando orden…';
  aviso.hidden = false;
  aviso.dataset.error = 'false';
  reintentar.hidden = true;

  try {
    if (!esUuid(id)) {
      mostrarError('No se encontró la orden.');
      return;
    }
    const respuesta = await fetch(`/api/v1/ordenes-produccion/${encodeURIComponent(id)}`, {
      headers: {Accept: 'application/json'},
    });
    if (respuesta.ok) {
      mostrarOrden(await respuesta.json());
      return;
    }
    const mensaje = {
      401: 'Iniciá sesión para consultar la orden.',
      403: 'Tu cuenta no tiene permiso para consultar órdenes.',
      404: 'No se encontró la orden.',
    }[respuesta.status];
    mostrarError(mensaje || 'No se pudo cargar la orden.', respuesta.status >= 500);
  } catch {
    mostrarError('No se pudo cargar la orden.', true);
  } finally {
    detalle.setAttribute('aria-busy', 'false');
  }
}

reintentar.addEventListener('click', cargar);
cargar();
