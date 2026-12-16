const formulario = document.querySelector('#seleccion');
const datosOrden = document.querySelector('#datos-orden');
const conflictos = document.querySelector('#conflictos');
const disponibilidad = document.querySelector('#disponibilidad');
const zonaPlanta = document.querySelector('#zona-planta');
const confirmar = document.querySelector('#confirmar');
const motivo = document.querySelector('#motivo');
const campoMotivo = document.querySelector('#campo-motivo');
const estadoGuardado = document.querySelector('#estado-guardado');
const recargarOrden = document.querySelector('#recargar-orden');
const historial = document.querySelector('#historial');
const estadoHistorial = document.querySelector('#estado-historial');
const eventos = document.querySelector('#eventos');
const masEventos = document.querySelector('#mas-eventos');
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
let consultaProgramacion;
let ordenActual;
let propuestaVerificada;
let requiereRecarga = false;
let guardando = false;
let paginaHistorial = 0;
let formatoPlanta;
let periodoOriginal = {};

async function consultar(ruta, signal, escritura) {
  const respuesta = await fetch('/api/v1/' + ruta, {
    signal, cache: 'no-store', ...escritura,
    headers: { Accept: 'application/json', ...escritura?.headers }
  });
  if (respuesta.status === 401 || respuesta.redirected) {
    throw new Error('Tu sesión terminó. Volvé a ingresar.');
  }
  if (respuesta.status === 403 || respuesta.status === 404) {
    throw new Error('La consulta no está disponible para tu cuenta.');
  }
  if (!respuesta.ok) {
    const problema = await respuesta.json().catch(() => ({}));
    const error = new Error(problema.detail || 'La operación no se pudo completar.');
    error.status = respuesta.status;
    throw error;
  }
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

function mostrarOrden(detalle) {
  ordenActual = detalle;
  const vigente = detalle.inicioProgramado && detalle.finProgramado
    ? ' · Programación vigente: ' + etiquetaSeleccion(detalle) : '';
  datosOrden.textContent = (detalle.codigo || detalle.id) + ' · ' + detalle.estado + ' · Cantidad objetivo: '
    + (detalle.cantidadObjetivo ?? 'Sin registrar') + vigente;
  datosOrden.hidden = false;
  campoMotivo.hidden = detalle.estado !== 'PROGRAMADA';
  motivo.disabled = campoMotivo.hidden;
}

function reiniciarHistorial() {
  paginaHistorial = 0;
  eventos.replaceChildren();
  historial.hidden = true;
  masEventos.hidden = true;
}

async function cargarOrden(conservarPropuesta = false) {
  if (guardando) return;
  const seleccion = { lineaId: linea.value, turnoId: turno.value, inicio: inicio.value, fin: fin.value };
  cargaLineas?.abort();
  limpiarResultados();
  reiniciarHistorial();
  ordenActual = null;
  datosOrden.hidden = true;
  if (!conservarPropuesta) {
    requiereRecarga = false;
    motivo.value = '';
    campoMotivo.hidden = true;
    motivo.disabled = true;
    estadoGuardado.textContent = '';
    recargarOrden.hidden = true;
  }
  const consulta = new AbortController();
  cargaLineas = consulta;
  recargarOrden.disabled = true;
  if (!conservarPropuesta) {
    opciones(linea, [], () => '', 'Elegí una línea');
    turno.value = '';
    inicio.value = '';
    fin.value = '';
    periodoOriginal = {};
  }
  linea.disabled = true;
  turno.disabled = true;
  validar.disabled = true;
  inicio.disabled = true;
  fin.disabled = true;
  resumen.textContent = 'Validá la selección para revisar el período.';
  if (!orden.value) {
    estado.textContent = '';
    resumen.textContent = 'Elegí una orden para comenzar.';
    return;
  }
  estado.textContent = 'Buscando líneas compatibles…';
  try {
    const ruta = 'ordenes-produccion/' + encodeURIComponent(orden.value);
    const detalle = await consultar(ruta, consulta.signal);
    if (consulta.signal.aborted) return;
    mostrarOrden(detalle);
    cargarHistorial();
    requiereRecarga = false;
    recargarOrden.hidden = true;
    if (!['BORRADOR', 'PROGRAMADA'].includes(detalle.estado)) {
      estado.textContent = 'La orden ya no admite cambios de programación.';
      resumen.textContent = 'Podés consultar su programación en el historial.';
      estadoGuardado.textContent = '';
      return;
    }
    const resultado = await leerPaginas(ruta + '/lineas-compatibles', 'lineas',
      datos => datos.pagina.totalPaginas, consulta.signal);
    if (consulta.signal.aborted) return;
    opciones(linea, resultado.items, fila => fila.ubicacion ? fila.nombre + ' · ' + fila.ubicacion : fila.nombre,
      'Elegí una línea');
    const lineaElegida = conservarPropuesta ? seleccion.lineaId : detalle.lineaId;
    const turnoElegido = conservarPropuesta ? seleccion.turnoId : detalle.turnoId;
    linea.value = resultado.items.some(fila => fila.id === lineaElegida) ? lineaElegida : '';
    turno.value = turnos.some(fila => fila.id === turnoElegido) ? turnoElegido : '';
    if (conservarPropuesta) {
      inicio.value = seleccion.inicio;
      fin.value = seleccion.fin;
    } else {
      cargarPeriodoOriginal(detalle);
    }
    mostrarOrden(detalle);
    if (conservarPropuesta) {
      estadoGuardado.textContent = linea.value || !lineaElegida
        ? 'Orden actualizada. Revisá el período vigente y validá tu propuesta.'
        : 'La línea anterior dejó de ser compatible. Elegí otra y validá la propuesta.';
    }
    estado.textContent = resultado.mensaje || (resultado.items.length ? '' : 'No hay líneas compatibles.');
    turno.disabled = !turnos.length;
    validar.disabled = linea.disabled || turno.disabled;
    inicio.disabled = validar.disabled;
    fin.disabled = validar.disabled;
  } catch (error) {
    if (!consulta.signal.aborted) estado.textContent = error.message;
  } finally {
    if (!consulta.signal.aborted) recargarOrden.disabled = false;
  }
}

async function cargarOpciones() {
  cargaLineas?.abort();
  limpiarResultados();
  reiniciarHistorial();
  ordenActual = null;
  requiereRecarga = false;
  estadoGuardado.textContent = '';
  recargarOrden.hidden = true;
  campoMotivo.hidden = true;
  motivo.disabled = true;
  motivo.value = '';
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
  periodoOriginal = {};
  estado.textContent = 'Cargando órdenes y turnos…';
  resumen.textContent = 'Elegí una orden para comenzar.';
  const totalPaginas = datos => datos.page.totalPages;
  try {
    const [ordenes, catalogo, configuracion] = await Promise.all([
      leerPaginas('ordenes-produccion', 'content', totalPaginas),
      leerPaginas('turnos', 'content', totalPaginas),
      consultar('ordenes-produccion/programacion/zona-horaria')
    ]);
    formatoPlanta = new Intl.DateTimeFormat('en-CA', {
      timeZone: configuracion.zonaHoraria, calendar: 'iso8601', numberingSystem: 'latn',
      year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit',
      minute: '2-digit', second: '2-digit', hourCycle: 'h23'
    });
    zonaPlanta.textContent = 'Horario de planta: ' + configuracion.zonaHoraria + '.';
    turnos = catalogo.items;
    opciones(orden, ordenes.items, fila => (fila.codigo || fila.id) + ' · ' + fila.estado, 'Elegí una orden');
    opciones(turno, turnos, fila => fila.nombre + ' · ' + fila.inicio + ' – ' + fila.fin, 'Elegí un turno');
    const seleccionInicial = new URLSearchParams(window.location.search).get('ordenId');
    if (seleccionInicial && ordenes.items.some(item => item.id === seleccionInicial)) {
      orden.value = seleccionInicial;
      orden.dispatchEvent(new Event('change'));
    }
    estado.textContent = !ordenes.items.length ? 'No hay órdenes disponibles.'
      : !turnos.length ? 'No hay turnos registrados.' : '';
  } catch (error) {
    estado.textContent = error.message;
  } finally {
    recargar.disabled = false;
  }
}

function horaLocal(instante, conFracciones = false) {
  if (!instante) return '';
  const partes = Object.fromEntries(formatoPlanta.formatToParts(new Date(instante))
    .map(parte => [parte.type, parte.value]));
  const fraccion = conFracciones ? instante.match(/(\.\d+)Z$/i)?.[1] || '' : '';
  return partes.year + '-' + partes.month + '-' + partes.day + 'T' + partes.hour + ':' + partes.minute + ':' + partes.second + fraccion;
}

function cargarPeriodoOriginal(detalle) {
  inicio.value = horaLocal(detalle.inicioProgramado);
  fin.value = horaLocal(detalle.finProgramado);
  periodoOriginal = {
    inicio: { visible: inicio.value, instante: detalle.inicioProgramado },
    fin: { visible: fin.value, instante: detalle.finProgramado }
  };
}

function instanteConservado(control) {
  const original = periodoOriginal[control.id];
  return original?.visible === control.value ? original.instante : null;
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

function limpiarResultados() {
  consultaProgramacion?.abort();
  conflictos.replaceChildren();
  disponibilidad.replaceChildren();
  propuestaVerificada = null;
  confirmar.hidden = true;
}

function agregarHallazgos(contenedor, titulo, mensajes) {
  const encabezado = document.createElement('h3');
  encabezado.textContent = titulo;
  const lista = document.createElement('ul');
  for (const mensaje of mensajes) {
    const fila = document.createElement('li');
    fila.textContent = mensaje;
    lista.append(fila);
  }
  contenedor.append(encabezado, lista);
}

function tramo(desde, hasta) {
  return horaLocal(desde, true).replace('T', ' ') + ' a ' + horaLocal(hasta, true).replace('T', ' ');
}

function mostrarConflictos(datos) {
  const ordenes = datos.conflictos.map(cruce => (cruce.codigo || cruce.ordenId) + ' · '
    + tramo(cruce.inicioSolapamiento, cruce.finSolapamiento));
  if (datos.pagina.totalElementos > ordenes.length) {
    ordenes.push('Se muestran ' + ordenes.length + ' de ' + datos.pagina.totalElementos + ' cruces.');
  }
  if (datos.ordenesSinPeriodoVerificado) {
    ordenes.push('Hay órdenes cuyo período no pudo verificarse.');
  }
  agregarHallazgos(conflictos, 'Otras órdenes', ordenes.length ? ordenes : ['Sin cruces registrados.']);

  const ventanas = datos.conflictosMantenimiento.map(cruce =>
    (cruce.maquinaNombre || cruce.maquinaCodigo || cruce.maquinaId) + ' · '
    + tramo(cruce.inicioSolapamiento, cruce.finSolapamiento));
  if (datos.estadoMantenimiento === 'NO_VERIFICADO') {
    ventanas.push('Hay ventanas confirmadas con datos incompletos.');
  }
  agregarHallazgos(conflictos, 'Mantenimiento', ventanas.length ? ventanas : ['Sin ventanas confirmadas que se crucen.']);

  if (datos.alternativasMantenimiento.length) {
    agregarHallazgos(conflictos, 'Alternativas compatibles sin cruce de mantenimiento',
      datos.alternativasMantenimiento.map(fila => (fila.operacionNombre || fila.operacionId) + ' · '
        + (fila.maquinaNombre || fila.maquinaCodigo || fila.maquinaId)));
  }
  if (datos.estadoMantenimiento !== 'SIN_CONFLICTOS') {
    const aviso = document.createElement('p');
    aviso.textContent = datos.alternativasMantenimiento.length
      ? 'Las alternativas son informativas. El cruce sigue bloqueando la programación.'
      : 'El resultado de mantenimiento impide confirmar este período.';
    conflictos.append(aviso);
  }
}

const cobertura = { CUBIERTO: 'Cubierto', FALTANTE: 'Faltante confirmado', NO_VERIFICADO: 'No verificado' };

function mostrarTramoPersonal(fila) {
  const datos = [tramo(fila.inicio, fila.fin), cobertura[fila.estado],
    'Disponibles verificados: ' + fila.disponiblesVerificados];
  if (fila.faltantesConfirmados != null) {
    datos.push('Faltantes confirmados: ' + fila.faltantesConfirmados);
  }
  return datos.join(' · ');
}

function mostrarDisponibilidad({ materiales, personal }) {
  const requisitos = ['Cobertura de materiales: ' + cobertura[materiales.estado]];
  if (materiales.cantidadObjetivo == null) {
    requisitos.push('Falta una cantidad objetivo válida para calcular los materiales.');
  }
  if (materiales.operacionesSinRecetaVerificada.length) {
    requisitos.push('Operaciones sin receta verificada: ' + materiales.operacionesSinRecetaVerificada.length + '.');
  }
  requisitos.push(...materiales.requeridos.map(fila => [
    (fila.nombre || fila.articuloId) + ' · ' + fila.cantidadRequerida + ' ' + fila.unidad + ' requeridos',
    fila.coberturaReservada != null && 'Reservado utilizable: ' + fila.coberturaReservada + ' ' + fila.unidad,
    fila.saldoUtilizable == null ? 'Saldo no verificado' : 'Saldo utilizable: ' + fila.saldoUtilizable + ' ' + fila.unidad,
    fila.faltanteConfirmado == null ? 'Faltante no verificado' : 'Faltante confirmado: ' + fila.faltanteConfirmado + ' ' + fila.unidad,
  ].filter(Boolean).join(' · ')));
  agregarHallazgos(disponibilidad, 'Materiales', requisitos);

  const dotacion = ['Cobertura general: ' + cobertura[personal.estado]];
  if (personal.dotacionMinima != null) dotacion.push('Dotación mínima: ' + personal.dotacionMinima);
  if (!personal.dotacion.length) dotacion.push('No se pudo verificar la dotación por tramo.');
  dotacion.push(...personal.dotacion.map(mostrarTramoPersonal));
  agregarHallazgos(disponibilidad, 'Personal', dotacion);
  for (const requisito of personal.capacitaciones) {
    const nombre = requisito.capacitacionNombre || requisito.capacitacionId;
    agregarHallazgos(disponibilidad, 'Capacitación · ' + nombre, [
      cobertura[requisito.estado] + ' · Personas requeridas: ' + (requisito.cantidadRequerida ?? 'No verificado'),
      ...requisito.tramos.map(mostrarTramoPersonal)
    ]);
  }
}

async function cargarResultado(consulta, ruta, contenedor, mostrar, mensaje) {
  try {
    const datos = await consultar(ruta, consulta.signal);
    if (!consulta.signal.aborted) {
      contenedor.replaceChildren();
      mostrar(datos);
      return datos;
    }
  } catch (error) {
    if (!consulta.signal.aborted) contenedor.textContent = mensaje + ' ' + error.message;
  }
  return null;
}

function etiquetaSeleccion(datos) {
  if (!datos?.inicioProgramado || !datos.finProgramado) return 'Sin programación';
  const opcionLinea = Array.from(linea.options).find(item => item.value === datos.lineaId);
  const opcionTurno = turnos.find(item => item.id === datos.turnoId);
  return [opcionLinea?.text || datos.lineaId, opcionTurno?.nombre || datos.turnoId,
    tramo(datos.inicioProgramado, datos.finProgramado)].filter(Boolean).join(' · ');
}

async function cargarHistorial() {
  const consulta = cargaLineas;
  const id = ordenActual.id;
  historial.hidden = false;
  masEventos.hidden = true;
  estadoHistorial.textContent = 'Cargando historial…';
  try {
    const ruta = 'ordenes-produccion/' + encodeURIComponent(id) + '/programacion/historial?size=10&page=' + paginaHistorial;
    const datos = await consultar(ruta, consulta.signal);
    if (consulta.signal.aborted) return;
    for (const evento of datos.content) {
      const fila = document.createElement('li');
      const titulo = document.createElement('strong');
      titulo.textContent = evento.tipo === 'ORDEN_REPROGRAMADA' ? 'Reprogramación' : 'Programación confirmada';
      fila.append(titulo);
      const detalles = [
        horaLocal(evento.ocurridoEn).replace('T', ' ') + ' · '
          + (evento.responsableNombre || evento.responsableId || 'Responsable sin registrar'),
        'Anterior · ' + etiquetaSeleccion(evento.detalle?.anterior),
        'Nueva · ' + etiquetaSeleccion(evento.detalle?.nuevo)
      ];
      if (evento.motivo) detalles.push('Motivo · ' + evento.motivo);
      for (const detalle of detalles) {
        const texto = document.createElement('span');
        texto.textContent = detalle;
        fila.append(texto);
      }
      eventos.append(fila);
    }
    estadoHistorial.textContent = datos.page.totalElements ? '' : 'Todavía no hay cambios registrados.';
    paginaHistorial++;
    masEventos.hidden = paginaHistorial >= datos.page.totalPages;
    masEventos.textContent = 'Ver eventos anteriores';
  } catch (error) {
    if (!consulta.signal.aborted) {
      estadoHistorial.textContent = 'No se pudo consultar el historial. ' + error.message;
      masEventos.hidden = false;
      masEventos.textContent = 'Reintentar historial';
    }
  }
}

function requiereAdvertencias(datos) {
  return !datos || datos.materiales.estado !== 'CUBIERTO' || datos.personal.estado !== 'CUBIERTO';
}

async function guardarProgramacion() {
  if (guardando || requiereRecarga || !propuestaVerificada) return;
  const anterior = ordenActual;
  const razon = motivo.value.trim();
  if (anterior.estado === 'PROGRAMADA' && !razon) {
    estadoGuardado.textContent = 'Ingresá el motivo de la reprogramación.';
    motivo.focus();
    return;
  }
  guardando = true;
  const controles = [orden, linea, turno, inicio, fin, motivo, validar, confirmar, recargar, recargarOrden, masEventos];
  const estabanDeshabilitados = controles.map(control => control.disabled);
  for (const control of controles) control.disabled = true;
  estadoGuardado.textContent = 'Guardando programación…';
  const propuesta = { ...propuestaVerificada, programadoEnEsperado: anterior.programadoEn ?? null, motivo: razon || null };
  try {
    const csrf = await consultar('csrf');
    const ruta = 'ordenes-produccion/' + encodeURIComponent(anterior.id) + '/programacion';
    const guardada = await consultar(ruta, undefined, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
      body: JSON.stringify(propuesta)
    });
    mostrarOrden(guardada);
    cargarPeriodoOriginal(guardada);
    orden.selectedOptions[0].text = (guardada.codigo || guardada.id) + ' · ' + guardada.estado;
    motivo.value = '';
    limpiarResultados();
    estadoGuardado.textContent = 'Programación guardada.';
    resumen.textContent = etiquetaSeleccion(guardada);
    // Cancela cualquier página de historial que se haya solicitado antes de guardar.
    cargaLineas.abort();
    cargaLineas = new AbortController();
    reiniciarHistorial();
    await cargarHistorial();
  } catch (error) {
    estadoGuardado.textContent = error.message;
    if (error.status === 409) {
      requiereRecarga = true;
      confirmar.hidden = true;
      recargarOrden.hidden = false;
      estadoGuardado.textContent += ' Recargá la orden para revisar el estado vigente y conservar tu propuesta.';
    }
  } finally {
    controles.forEach((control, indice) => { control.disabled = estabanDeshabilitados[indice]; });
    motivo.disabled = campoMotivo.hidden;
    if (requiereRecarga) validar.disabled = true;
    guardando = false;
  }
}

formulario.addEventListener('submit', async evento => {
  evento.preventDefault();
  if (guardando || requiereRecarga || !ordenActual || !formulario.reportValidity()) return;
  limpiarResultados();
  const inicioInstante = instanteConservado(inicio);
  const finInstante = instanteConservado(fin);
  const inicioLocal = inicioInstante ? horaLocal(inicioInstante, true) : inicio.value;
  const finLocal = finInstante ? horaLocal(finInstante, true) : fin.value;
  if (!contieneInicio(turnos.find(fila => fila.id === turno.value), inicioLocal.split('T')[1])) {
    resumen.textContent = 'El inicio debe caer dentro del turno elegido.';
  } else {
    resumen.textContent = orden.selectedOptions[0].text + ' · ' + linea.selectedOptions[0].text
      + ' · ' + turno.selectedOptions[0].text + ' · ' + inicioLocal.replace('T', ' ')
      + ' a ' + finLocal.replace('T', ' ') + '. Selección válida.';
    const consulta = new AbortController();
    consultaProgramacion = consulta;
    conflictos.textContent = 'Consultando cruces…';
    disponibilidad.textContent = 'Consultando materiales y personal…';
    let periodo;
    try {
      const horas = new URLSearchParams();
      horas.set(inicioInstante ? 'inicioInstante' : 'inicio', inicioInstante || inicio.value);
      horas.set(finInstante ? 'finInstante' : 'fin', finInstante || fin.value);
      periodo = await consultar('ordenes-produccion/programacion/periodo?' + horas, consulta.signal);
    } catch (error) {
      if (!consulta.signal.aborted) {
        conflictos.replaceChildren();
        disponibilidad.replaceChildren();
        resumen.textContent = error.message;
      }
      return;
    }
    if (consulta.signal.aborted) return;
    const parametros = new URLSearchParams({
      lineaId: linea.value,
      ...periodo
    });
    const ruta = 'ordenes-produccion/' + encodeURIComponent(orden.value);
    const [cruces, recursos] = await Promise.all([
      cargarResultado(consulta, ruta + '/conflictos-programacion?' + parametros, conflictos, mostrarConflictos,
        'No se pudieron verificar los cruces.'),
      cargarResultado(consulta, ruta + '/disponibilidad-programacion?' + parametros, disponibilidad, mostrarDisponibilidad,
        'No se pudo consultar la disponibilidad de materiales y personal.')
    ]);
    if (consulta.signal.aborted) return;
    const sinCruces = cruces?.estadoOrdenes === 'SIN_CONFLICTOS' && cruces?.estadoMantenimiento === 'SIN_CONFLICTOS';
    if (!sinCruces) {
      estadoGuardado.textContent = 'No se puede confirmar hasta descartar conflictos de órdenes y mantenimiento.';
      return;
    }
    propuestaVerificada = { ...Object.fromEntries(parametros), turnoId: turno.value };
    const advertencias = requiereAdvertencias(recursos);
    confirmar.textContent = advertencias ? 'Confirmar con advertencias' : 'Confirmar programación';
    confirmar.hidden = false;
    estadoGuardado.textContent = advertencias ? 'Revisá los faltantes o datos pendientes antes de guardar.' : '';
  }
});
formulario.addEventListener('input', evento => {
  if (evento.target === motivo) return;
  limpiarResultados();
  if (!requiereRecarga) estadoGuardado.textContent = '';
  resumen.textContent = 'Validá la selección para revisar el período.';
});
orden.addEventListener('change', () => cargarOrden());
recargar.addEventListener('click', cargarOpciones);
recargarOrden.addEventListener('click', () => cargarOrden(true));
confirmar.addEventListener('click', guardarProgramacion);
masEventos.addEventListener('click', cargarHistorial);
cargarOpciones();
