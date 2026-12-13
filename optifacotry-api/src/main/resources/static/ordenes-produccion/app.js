const porId = id => document.getElementById(id);
const listado = porId('listado');
const aviso = porId('aviso');
const tabla = porId('tabla');
const filas = porId('filas');
const paginacion = porId('paginacion');
const anterior = porId('anterior');
const siguiente = porId('siguiente');
const reintentar = porId('reintentar');
const numero = new Intl.NumberFormat('es-BO', {maximumFractionDigits: 20});
let paginaActual = null;
let paginaSolicitada = 0;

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

async function cargar(pagina) {
  paginaSolicitada = pagina;
  listado.setAttribute('aria-busy', 'true');
  mostrarAviso('Cargando órdenes…');
  reintentar.hidden = true;
  anterior.disabled = true;
  siguiente.disabled = true;

  try {
    const respuesta = await fetch(`/api/v1/ordenes-produccion?sort=codigo&sort=id&page=${pagina}`, {
      headers: {Accept: 'application/json'},
    });
    if (respuesta.status === 401) throw new Error('Iniciá sesión para consultar las órdenes.');
    if (respuesta.status === 403) throw new Error('Tu cuenta no tiene permiso para consultar las órdenes.');
    if (!respuesta.ok) throw new Error('No se pudieron cargar las órdenes.');
    const resultado = await respuesta.json();
    paginaActual = resultado.page;
    filas.replaceChildren(...resultado.content.map(fila));
    const vacia = resultado.content.length === 0;
    tabla.hidden = vacia;
    mostrarAviso(vacia ? (paginaActual.totalElements ? 'Esta página ya no tiene órdenes.' : 'No hay órdenes para mostrar.') : '');
    paginacion.hidden = paginaActual.number === 0 && paginaActual.totalPages <= 1;
    porId('pagina').textContent = paginaActual.number < paginaActual.totalPages
      ? `Página ${paginaActual.number + 1} de ${paginaActual.totalPages}`
      : 'Página sin resultados';
  } catch (error) {
    mostrarAviso(error.message, true);
    reintentar.hidden = false;
  } finally {
    listado.setAttribute('aria-busy', 'false');
    anterior.disabled = !paginaActual || paginaActual.number === 0;
    siguiente.disabled = !paginaActual || paginaActual.number + 1 >= paginaActual.totalPages;
  }
}

anterior.addEventListener('click', () => cargar(paginaActual.number - 1));
siguiente.addEventListener('click', () => cargar(paginaActual.number + 1));
reintentar.addEventListener('click', () => cargar(paginaSolicitada));
cargar(0);
