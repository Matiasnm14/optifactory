import {codigoDe, conContexto, datosDe, esUuid, filtrosDe, paginaDe, rutaListado} from './comun.js';

const porId = id => document.getElementById(id);
const listado = porId('listado');
const aviso = porId('aviso');
const tabla = porId('tabla');
const filas = porId('filas');
const paginacion = porId('paginacion');
const anterior = porId('anterior');
const siguiente = porId('siguiente');
const reintentar = porId('reintentar');
const formulario = porId('consulta');
const contextoInicial = new URLSearchParams(window.location.search);
let paginaActual = null;
let paginaSolicitada = 0;
let criteriosActivos = filtrosDe(contextoInicial);
let solicitudActiva;

function fila(orden) {
  const renglon = document.createElement('tr');
  const identificador = document.createElement('th');
  identificador.scope = 'row';
  const enlace = document.createElement('a');
  enlace.href = conContexto(rutaListado + encodeURIComponent(orden.id), criteriosActivos, paginaActual.number);
  enlace.textContent = codigoDe(orden);
  identificador.append(enlace);
  renglon.append(identificador);

  for (const [campo, contenido] of datosDe(orden)) {
    const celda = document.createElement('td');
    celda.textContent = contenido;
    if (campo === 'Cantidad objetivo') celda.className = 'cantidad';
    renglon.append(celda);
  }
  return renglon;
}

function mostrarAviso(mensaje, error = false) {
  aviso.textContent = mensaje;
  aviso.hidden = !mensaje;
  aviso.dataset.error = String(error);
}

function descartarResultados() {
  paginaActual = null;
  filas.replaceChildren();
  tabla.hidden = true;
  paginacion.hidden = true;
}

async function cargar(pagina) {
  solicitudActiva?.abort();
  const solicitud = new AbortController();
  solicitudActiva = solicitud;
  paginaSolicitada = pagina;
  listado.setAttribute('aria-busy', 'true');
  mostrarAviso('Cargando órdenes…');
  reintentar.hidden = true;
  anterior.disabled = true;
  siguiente.disabled = true;

  const parametros = new URLSearchParams(criteriosActivos);
  parametros.append('sort', 'codigo');
  parametros.set('page', pagina);
  try {
    const respuesta = await fetch(`/api/v1/ordenes-produccion?${parametros}`, {
      headers: {Accept: 'application/json'},
      signal: solicitud.signal,
    });
    if (solicitud.signal.aborted) return;
    if (respuesta.status === 401 || respuesta.status === 403) descartarResultados();
    if (!respuesta.ok) {
      const admiteDetalle = respuesta.status === 400 || respuesta.status === 409;
      const problema = admiteDetalle ? await respuesta.json().catch(() => null) : null;
      const mensaje = {
        400: problema?.detail || 'Revisá los criterios de búsqueda.',
        401: 'Iniciá sesión para consultar las órdenes.',
        403: 'Tu cuenta no tiene permiso para consultar las órdenes.',
        409: problema?.detail || 'Usá un identificador de orden más preciso.',
      }[respuesta.status];
      if (!solicitud.signal.aborted) {
        mostrarAviso(mensaje || 'No se pudieron cargar las órdenes.', true);
        reintentar.hidden = respuesta.status < 500;
      }
      return;
    }
    const resultado = await respuesta.json();
    if (solicitud.signal.aborted) return;
    const ultimaPagina = Math.max(0, resultado.page.totalPages - 1);
    if (pagina > ultimaPagina) {
      return cargar(ultimaPagina);
    }
    paginaActual = resultado.page;
    history.replaceState(null, '', conContexto(rutaListado, criteriosActivos, paginaActual.number));
    filas.replaceChildren(...resultado.content.map(fila));
    const vacia = resultado.content.length === 0;
    tabla.hidden = vacia;
    const sinResultados = criteriosActivos.size
      ? 'No se encontraron órdenes. Podés modificar o limpiar la búsqueda.' : 'No hay órdenes para mostrar.';
    mostrarAviso(vacia ? sinResultados : '');
    paginacion.hidden = paginaActual.totalPages <= 1;
    porId('pagina').textContent = paginacion.hidden ? '' : `Página ${paginaActual.number + 1} de ${paginaActual.totalPages}`;
  } catch {
    if (!solicitud.signal.aborted) {
      mostrarAviso('No se pudieron cargar las órdenes.', true);
      reintentar.hidden = false;
    }
  } finally {
    if (solicitudActiva === solicitud) {
      listado.setAttribute('aria-busy', 'false');
      anterior.disabled = !paginaActual || paginaActual.number === 0;
      siguiente.disabled = !paginaActual || paginaActual.number + 1 >= paginaActual.totalPages;
    }
  }
}

function aplicarCriterios() {
  criteriosActivos = filtrosDe(new FormData(formulario));
  descartarResultados();
  cargar(0);
}

function prepararCatalogo(recurso, etiquetaPlural) {
  const selector = porId(recurso);
  const boton = porId(`mas-${recurso}`);
  const estado = porId(`estado-${recurso}`);
  let pagina = 0;

  function agregarOpcion(item) {
    const nombre = item.codigo ? `${item.nombre} · ${item.codigo}` : item.nombre;
    const existente = Array.from(selector.options).find(opcion => opcion.value === item.id);
    if (existente) existente.text = nombre;
    else selector.add(new Option(nombre, item.id));
  }

  async function cargarOpciones() {
    boton.disabled = true;
    estado.hidden = false;
    estado.textContent = `Cargando ${etiquetaPlural}…`;
    try {
      const respuesta = await fetch(`/api/v1/${recurso}?sort=nombre&sort=id&size=50&page=${pagina}`, {
        headers: {Accept: 'application/json'},
      });
      if (!respuesta.ok) throw new Error();
      const resultado = await respuesta.json();
      resultado.content.forEach(agregarOpcion);
      pagina = resultado.page.number + 1;
      estado.hidden = true;
      boton.textContent = `Cargar más ${etiquetaPlural}`;
      boton.hidden = pagina >= resultado.page.totalPages;
    } catch {
      estado.textContent = `No se pudieron cargar ${etiquetaPlural}.`;
      boton.textContent = `Reintentar carga de ${etiquetaPlural}`;
      boton.hidden = false;
    } finally {
      boton.disabled = false;
    }
  }

  async function resolverFiltroInicial() {
    const id = criteriosActivos.get(selector.name);
    if (!id) return;
    selector.add(new Option('Selección anterior', id));
    selector.value = id;
    if (!esUuid(id)) return;
    try {
      const respuesta = await fetch(`/api/v1/${recurso}/${encodeURIComponent(id)}`, {
        headers: {Accept: 'application/json'},
      });
      if (respuesta.ok) agregarOpcion(await respuesta.json());
    } catch {
      // La opción sigue seleccionada y puede resolverse al cargar su página del catálogo.
    }
  }

  boton.addEventListener('click', cargarOpciones);
  resolverFiltroInicial();
  cargarOpciones();
}

formulario.addEventListener('submit', evento => {
  evento.preventDefault();
  aplicarCriterios();
});
porId('limpiar').addEventListener('click', () => {
  formulario.reset();
  aplicarCriterios();
});
anterior.addEventListener('click', () => cargar(paginaActual.number - 1));
siguiente.addEventListener('click', () => cargar(paginaActual.number + 1));
reintentar.addEventListener('click', () => cargar(paginaSolicitada));
for (const [nombre, valor] of criteriosActivos) {
  const campo = formulario.elements.namedItem(nombre);
  if (campo && nombre !== 'productoId' && nombre !== 'lineaId') campo.value = valor;
}
prepararCatalogo('productos', 'productos');
prepararCatalogo('lineas', 'líneas');
cargar(paginaDe(contextoInicial));
