const formulario = document.querySelector('#seleccion');
const datosOrden = document.querySelector('#datos-orden');
const { orden, linea, turno, inicio, fin, validar, estado, resumen, recargar } = Object.fromEntries(
  ['orden', 'linea', 'turno', 'inicio', 'fin', 'validar', 'estado', 'resumen', 'recargar']
    .map(id => [id, document.getElementById(id)])
);

const causas = {
  SIN_VERSION: 'La orden aún no tiene una versión de producto.',
  SIN_OPERACIONES: 'La versión del producto aún no tiene operaciones.',
  SIN_COBERTURA_COMPLETA: 'Ninguna línea es compatible con todas las operaciones.'
};
let turnos = [];
let cargaLineas;

async function consultar(ruta, signal) {
  const respuesta = await fetch('/api/v1/' + ruta, {
    signal, cache: 'no-store', headers: { Accept: 'application/json' }
  });
  if (respuesta.status === 401 || respuesta.redirected) {
    throw new Error('Tu sesión terminó. Volvé a ingresar.');
  }
  if (respuesta.status === 403 || respuesta.status === 404) {
    throw new Error('La consulta no está disponible para tu cuenta.');
  }
  if (!respuesta.ok) throw new Error('No se pudieron cargar los datos. Probá recargando las opciones.');
  return respuesta.json();
}

async function leerPaginas(ruta, item, pagina, signal) {
  const resultados = new Map();
  for (let numero = 0; ; numero++) {
    const datos = await consultar(ruta + '?size=50&page=' + numero, signal);
    if (datos.estado && datos.estado !== 'DISPONIBLE') {
      return { items: [], mensaje: causas[datos.estado] || 'No hay líneas compatibles.' };
    }
    for (const fila of datos[item]) resultados.set(fila.id, fila);
    if (numero + 1 >= pagina(datos)) return { items: [...resultados.values()] };
  }
}

function opciones(control, filas, etiqueta, aviso) {
  control.replaceChildren(new Option(aviso, ''), ...filas.map(fila => new Option(etiqueta(fila), fila.id)));
  control.disabled = filas.length === 0;
}

async function cargarOrden() {
  cargaLineas?.abort();
  const consulta = new AbortController();
  cargaLineas = consulta;
  opciones(linea, [], () => '', 'Elegí una línea');
  validar.disabled = true;
  inicio.disabled = true;
  fin.disabled = true;
  datosOrden.hidden = true;
  turno.value = '';
  inicio.value = '';
  fin.value = '';
  if (!orden.value) {
    estado.textContent = '';
    resumen.textContent = 'Elegí una orden para comenzar.';
    return;
  }
  estado.textContent = 'Buscando líneas compatibles…';
  try {
    const ruta = 'ordenes-produccion/' + encodeURIComponent(orden.value);
    const [detalle, resultado] = await Promise.all([
      consultar(ruta, consulta.signal),
      leerPaginas(ruta + '/lineas-compatibles', 'lineas', datos => datos.pagina.totalPaginas, consulta.signal)
    ]);
    if (consulta.signal.aborted) return;
    opciones(linea, resultado.items, fila => fila.ubicacion ? fila.nombre + ' · ' + fila.ubicacion : fila.nombre,
      'Elegí una línea');
    linea.value = resultado.items.some(fila => fila.id === detalle.lineaId) ? detalle.lineaId : '';
    turno.value = turnos.some(fila => fila.id === detalle.turnoId) ? detalle.turnoId : '';
    inicio.value = horaLocal(detalle.inicioProgramado);
    fin.value = horaLocal(detalle.finProgramado);
    datosOrden.textContent = (detalle.codigo || detalle.id) + ' · ' + detalle.estado + ' · Cantidad objetivo: '
      + (detalle.cantidadObjetivo ?? 'Sin registrar');
    datosOrden.hidden = false;
    estado.textContent = resultado.mensaje || (resultado.items.length ? '' : 'No hay líneas compatibles.');
    validar.disabled = linea.disabled || turno.disabled;
    inicio.disabled = validar.disabled;
    fin.disabled = validar.disabled;
  } catch (error) {
    if (!consulta.signal.aborted) estado.textContent = error.message;
  }
}

async function cargarOpciones() {
  cargaLineas?.abort();
  recargar.disabled = true;
  validar.disabled = true;
  inicio.disabled = true;
  fin.disabled = true;
  opciones(orden, [], () => '', 'Elegí una orden');
  opciones(linea, [], () => '', 'Elegí una línea');
  opciones(turno, [], () => '', 'Elegí un turno');
  datosOrden.hidden = true;
  inicio.value = '';
  fin.value = '';
  estado.textContent = 'Cargando órdenes y turnos…';
  resumen.textContent = 'Elegí una orden para comenzar.';
  const totalPaginas = datos => datos.page.totalPages;
  try {
    const [ordenes, catalogo] = await Promise.all([
      leerPaginas('ordenes-produccion', 'content', totalPaginas),
      leerPaginas('turnos', 'content', totalPaginas)
    ]);
    const programables = ordenes.items.filter(fila => ['BORRADOR', 'PROGRAMADA'].includes(fila.estado));
    turnos = catalogo.items;
    opciones(orden, programables, fila => (fila.codigo || fila.id) + ' · ' + fila.estado, 'Elegí una orden');
    opciones(turno, turnos, fila => fila.nombre + ' · ' + fila.inicio + ' – ' + fila.fin, 'Elegí un turno');
    estado.textContent = !programables.length ? 'No hay órdenes disponibles para programar.'
      : !turnos.length ? 'No hay turnos registrados.' : '';
  } catch (error) {
    estado.textContent = error.message;
  } finally {
    recargar.disabled = false;
  }
}

function horaLocal(instante) {
  if (!instante) return '';
  return new Date(Date.parse(instante) - 4 * 3600 * 1000).toISOString().slice(0, 19);
}

function segundos(hora) {
  const [h, m, s = 0] = hora.split(':').map(Number);
  return h * 3600 + m * 60 + s;
}

function contieneInicio(turnoElegido, hora) {
  const desde = segundos(turnoElegido.inicio);
  const hasta = segundos(turnoElegido.fin);
  const instante = segundos(hora);
  return desde < hasta ? desde <= instante && instante < hasta
    : desde > hasta && (desde <= instante || instante < hasta);
}

formulario.addEventListener('submit', evento => {
  evento.preventDefault();
  const desde = inicio.value + '-04:00';
  const hasta = fin.value + '-04:00';
  if (!(Date.parse(desde) < Date.parse(hasta))) {
    resumen.textContent = 'El fin debe ser posterior al inicio.';
  } else if (!contieneInicio(turnos.find(fila => fila.id === turno.value), inicio.value.split('T')[1])) {
    resumen.textContent = 'El inicio debe caer dentro del turno elegido.';
  } else {
    resumen.textContent = orden.selectedOptions[0].text + ' · ' + linea.selectedOptions[0].text
      + ' · ' + turno.selectedOptions[0].text + ' · ' + inicio.value.replace('T', ' ')
      + ' a ' + fin.value.replace('T', ' ') + '. Selección válida.';
  }
});
formulario.addEventListener('input', () => { resumen.textContent = 'Validá la selección para revisar el período.'; });
orden.addEventListener('change', cargarOrden);
recargar.addEventListener('click', cargarOpciones);
cargarOpciones();
