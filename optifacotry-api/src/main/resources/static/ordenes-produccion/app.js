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
const numero = new Intl.NumberFormat('es-BO', {maximumFractionDigits: 20});
let paginaActual = null;
let paginaSolicitada = 0;
let criteriosActivos = new URLSearchParams();
let solicitudActiva;

function etiqueta(valor, respaldo) {
  if (!valor) return respaldo;
  const texto = valor.replaceAll('_', ' ').toLocaleLowerCase('es-BO');
  return texto[0].toLocaleUpperCase('es-BO') + texto.slice(1);
}

function fechaCalendario(valor) {
  if (!valor) return 'Sin fecha';
  const [anio, mes, dia] = valor.split('-');
  return `${dia}/${mes}/${anio}`;
}

function fila(orden) {
  const renglon = document.createElement('tr');
  const identificador = document.createElement('th');
  identificador.scope = 'row';
  identificador.textContent = orden.codigo || orden.id;
  renglon.append(identificador);

  const celdas = [
    [orden.productoNombre || 'Sin producto'],
    [orden.cantidadObjetivo == null ? 'Sin cantidad' : numero.format(orden.cantidadObjetivo), 'cantidad'],
    [etiqueta(orden.estado, 'Sin estado')],
    [etiqueta(orden.prioridad, 'Sin prioridad')],
    [orden.lineaNombre || (orden.lineaId ? 'Sin nombre disponible' : 'Sin asignar')],
    [fechaCalendario(orden.fechaObjetivo)],
  ];
  for (const [contenido, clase] of celdas) {
    const celda = document.createElement('td');
    celda.textContent = contenido;
    if (clase) celda.className = clase;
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
      const problema = respuesta.status === 400 ? await respuesta.json().catch(() => null) : null;
      const mensaje = {
        400: problema?.detail || 'Revisá los criterios de búsqueda.',
        401: 'Iniciá sesión para consultar las órdenes.',
        403: 'Tu cuenta no tiene permiso para consultar las órdenes.',
      }[respuesta.status];
      if (!solicitud.signal.aborted) {
        mostrarAviso(mensaje || 'No se pudieron cargar las órdenes.', true);
        reintentar.hidden = respuesta.status < 500;
      }
      return;
    }
    const resultado = await respuesta.json();
    if (solicitud.signal.aborted) return;
    paginaActual = resultado.page;
    filas.replaceChildren(...resultado.content.map(fila));
    const vacia = resultado.content.length === 0;
    tabla.hidden = vacia;
    if (vacia && paginaActual.totalElements === 0) {
      mostrarAviso(criteriosActivos.size ? 'No se encontraron órdenes. Podés modificar o limpiar la búsqueda.' : 'No hay órdenes para mostrar.');
    } else {
      mostrarAviso(vacia ? 'Esta página ya no tiene órdenes.' : '');
    }
    paginacion.hidden = paginaActual.number === 0 && paginaActual.totalPages <= 1;
    porId('pagina').textContent = paginaActual.number < paginaActual.totalPages
      ? `Página ${paginaActual.number + 1} de ${paginaActual.totalPages}`
      : 'Página sin resultados';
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
  criteriosActivos = new URLSearchParams();
  for (const [nombre, valor] of new FormData(formulario)) {
    if (valor.trim()) criteriosActivos.set(nombre, valor.trim());
  }
  descartarResultados();
  cargar(0);
}

function prepararCatalogo(recurso, etiquetaPlural) {
  const selector = porId(recurso);
  const boton = porId(`mas-${recurso}`);
  const estado = porId(`estado-${recurso}`);
  let pagina = 0;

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
      for (const item of resultado.content) {
        selector.add(new Option(item.codigo ? `${item.nombre} · ${item.codigo}` : item.nombre, item.id));
      }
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

  boton.addEventListener('click', cargarOpciones);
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
prepararCatalogo('productos', 'productos');
prepararCatalogo('lineas', 'líneas');
cargar(0);
