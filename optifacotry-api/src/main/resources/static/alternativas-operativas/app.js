const el = id => document.getElementById(id);
const base = '/api/v1/evaluaciones-interrupcion';
const form = el('comparison');
const input = name => form.elements.namedItem(name);
const date = new Intl.DateTimeFormat('es-BO', {dateStyle: 'medium', timeStyle: 'short'});
const fecha = value => value ? date.format(new Date(value)) : 'Sin verificar';
const tipos = {ESPERAR_REPARACION: 'Esperar reparación', TRASLADAR_PRODUCCION: 'Trasladar producción'};
const uuid = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
let revision = 0;
let comparacionVisible;
const decisionForm = el('decision-form');
const decisionButton = decisionForm.querySelector('button');
let vistaAplicacion;
let revisionAplicacion = 0;

function notice(message, error = false) {
  const node = el('notice');
  node.textContent = message;
  node.className = message ? (error ? 'notice error' : 'notice') : '';
}

async function request(url, data) {
  const options = {headers: {Accept: 'application/json'}};
  if (data) {
    const csrf = await request('/api/v1/csrf');
    options.method = 'POST';
    options.headers[csrf.headerName] = csrf.token;
    options.headers['Content-Type'] = 'application/json';
    options.body = JSON.stringify(data);
  }
  const response = await fetch(url, options);
  if (response.status === 204) return null;
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    const error = new Error(result.detail || ({
      400: 'Revisa los datos enviados.',
      401: 'Inicia sesión para consultar esta página.',
      403: 'Se requiere el rol de supervisión de producción.',
      404: 'El recurso solicitado no está disponible en el área de la orden.',
    })[response.status] || 'No se completó la consulta (' + response.status + ').');
    error.status = response.status;
    error.result = result;
    throw error;
  }
  return result;
}

function datalist(id, rows, label) {
  el(id).replaceChildren(...rows.map(row => {
    const choice = document.createElement('option');
    choice.value = row.id;
    choice.label = label(row);
    return choice;
  }));
}

function cambiarInterrupcion() {
  ++revision;
  comparacionVisible = null;
  el('results').hidden = true;
  el('result-options').replaceChildren();
  el('affected').replaceChildren();
  el('approved-decision').replaceChildren();
  el('approved-decision').hidden = true;
  reiniciarAplicacion();
  el('decision-message').textContent = '';
  decisionForm.hidden = true;
  decisionForm.reset();
  decisionForm.elements.namedItem('alternativaId').replaceChildren();
  decisionButton.disabled = true;
  el('compare').disabled = false;
  const url = new URL(location.href);
  if (url.searchParams.has('id')) {
    url.searchParams.delete('id');
    history.replaceState(null, '', url);
  }
  notice('');
  return revision;
}

function validarId(value, campo) {
  if (!uuid.test(value)) throw new Error('Selecciona o pega un ID válido para ' + campo + '.');
  return value;
}

function contexto() {
  return {
    ordenId: validarId(input('orden').value.trim(), 'la orden'),
    paradaId: validarId(input('parada').value.trim(), 'la parada'),
  };
}

function fields(parent, fields) {
  parent.replaceChildren();
  for (const [label, value] of Object.entries(fields)) {
    const name = document.createElement('dt');
    name.textContent = label;
    const detail = document.createElement('dd');
    detail.textContent = value ?? 'Sin verificar';
    parent.append(name, detail);
  }
}

function renderContext(item) {
  fields(el('affected'), {
    Orden: item.ordenCodigo || item.ordenId,
    Parada: item.descripcionParada || item.paradaId,
    'Inicio de parada': fecha(item.inicioParada),
    'Línea afectada': item.lineaAfectada || item.lineaAfectadaId,
    Máquina: item.maquinaAfectada || item.maquinaAfectadaId,
    Pendiente: item.cantidadPendiente == null ? null : item.cantidadPendiente + ' ' + (item.unidad || ''),
    'Revisión de avance': item.revisionAvance,
  });
}

function escenarios() {
  return Array.from(el('options').querySelectorAll('fieldset'));
}

function actualizarOpciones() {
  const rows = escenarios();
  el('add').disabled = rows.length >= 10;
  for (const row of rows) row.querySelector('.remove').disabled = rows.length <= 2;
}

function add(tipo) {
  const row = el('option').content.firstElementChild.cloneNode(true);
  const tipoInput = row.querySelector('[name=tipo]');
  tipoInput.value = tipo;
  const linea = row.querySelector('[name=lineaId]');
  const update = () => {
    const traslado = tipoInput.value === 'TRASLADAR_PRODUCCION';
    linea.closest('label').hidden = !traslado;
    linea.required = traslado;
  };
  tipoInput.addEventListener('change', update);
  row.querySelector('.remove').addEventListener('click', () => {
    row.remove();
    actualizarOpciones();
  });
  update();
  el('options').append(row);
  actualizarOpciones();
}

function readOption(row) {
  const value = name => row.querySelector('[name=' + name + ']').value.trim();
  const tipo = value('tipo');
  const inicio = value('disponibleDesde');
  return {
    nombre: value('nombre'), tipo,
    lineaId: tipo === 'TRASLADAR_PRODUCCION' ? validarId(value('lineaId'), 'la línea de destino') : null,
    disponibleDesde: inicio ? new Date(inicio).toISOString() : null,
    supuestos: value('supuestos'),
  };
}

function list(parent, title, values) {
  const label = document.createElement('h4');
  label.textContent = title;
  const items = document.createElement('ul');
  for (const value of values.length ? values : ['Sin registros']) {
    const item = document.createElement('li');
    item.textContent = value;
    items.append(item);
  }
  parent.append(label, items);
}

function reiniciarAplicacion() {
  ++revisionAplicacion;
  vistaAplicacion = null;
  el('application').hidden = true;
  el('application-start').value = '';
  el('application-start').disabled = false;
  el('application-details').replaceChildren();
  el('application-status').textContent = '';
  el('preview-application').hidden = false;
  el('preview-application').disabled = false;
  el('confirm-application').hidden = true;
}

function mostrarResultadoAplicacion(resultado) {
  if (!resultado) return;
  const aplicado = resultado.estado === 'APLICADA';
  if (aplicado) {
    ++revisionAplicacion;
    vistaAplicacion = null;
    el('preview-application').disabled = true;
    el('confirm-application').disabled = true;
  }
  el('preview-application').hidden = aplicado;
  el('application-start').disabled = aplicado;
  el('confirm-application').hidden = true;
  el('application-status').textContent = aplicado
    ? 'Aplicación registrada el ' + fecha(resultado.registradaEn) + '.'
    : 'Aplicación pendiente. Vuelve a verificar las condiciones antes de confirmar.';
  const detalle = el('application-details');
  detalle.replaceChildren();
  list(detalle, 'Resultado de los cambios', resultado.cambios.map(c =>
    ({PROGRAMACION: 'Programación', RECURSOS: 'Recursos'}[c.entidad] || c.entidad) +
    ' · ' + (c.estado === 'REALIZADO' ? 'Realizado' : 'Pendiente') + (c.motivo ? ' · ' + c.motivo : '')));
  if (!aplicado) mostrarCondiciones(detalle, resultado);
  if (aplicado) {
    const hecho = resultado.cambios.find(c => c.entidad === 'PROGRAMACION')?.realizado;
    if (hecho) mostrarProgramacion(detalle, 'Programación aplicada', hecho);
  }
}

function mostrarCondiciones(detalle, vista) {
  for (const [titulo, condicion] of Object.entries({
    Restricciones: vista.restricciones, 'Datos sin verificar': vista.datosNoVerificables, Avisos: vista.avisos,
  })) {
    const valores = Object.values(condicion || {});
    if (valores.length) list(detalle, titulo, valores);
  }
}

function mostrarProgramacion(detalle, titulo, horario) {
  list(detalle, titulo, [
    'Línea: ' + (horario.linea || horario.lineaId || 'Sin verificar'),
    'Inicio: ' + fecha(horario.inicio),
    'Fin: ' + fecha(horario.fin),
  ]);
}

function consultarAplicacion(result) {
  const version = revisionAplicacion;
  return request(base + '/' + result.id + '/aplicacion').then(resultado => {
    if (comparacionVisible === result && (resultado?.estado === 'APLICADA' || version === revisionAplicacion)) {
      mostrarResultadoAplicacion(resultado);
    }
    return true;
  }).catch(error => {
    result.consultaAplicacion = null;
    if (comparacionVisible === result) el('application-status').textContent = error.message;
    return false;
  });
}

function renderDecision(result) {
  const decision = result.decision;
  const summary = el('approved-decision');
  summary.hidden = !decision;
  decisionForm.hidden = Boolean(decision);
  decisionButton.disabled = Boolean(decision);
  if (decision) {
    const elegida = result.alternativas.find(item => item.id === decision.alternativaId);
    fields(summary, {
      Aprobada: elegida?.nombre || decision.alternativaId,
      Justificación: decision.justificacion,
      Responsable: decision.nombreResponsable || decision.aprobadoPor,
      Fecha: fecha(decision.aprobadoEn),
    });
    el('application').hidden = false;
    ++revisionAplicacion;
    result.consultaAplicacion = consultarAplicacion(result);
    return;
  }
  decisionForm.reset();
  const select = decisionForm.elements.namedItem('alternativaId');
  select.replaceChildren(new Option('Selecciona una alternativa', ''), ...result.alternativas.map(
    item => new Option(item.nombre, item.id),
  ));
}

async function render(result, verificarDecision = false) {
  comparacionVisible = result;
  el('decision-message').textContent = '';
  renderContext(result.contexto);
  el('result-options').replaceChildren();
  for (const item of result.alternativas) {
    const card = document.createElement('article');
    card.className = 'scenario';
    const title = document.createElement('h3');
    title.textContent = item.nombre;
    const details = document.createElement('dl');
    fields(details, {
      Tipo: tipos[item.tipo], Línea: item.linea || item.lineaId, Supuestos: item.supuestos,
      Pendiente: item.cantidadPendiente == null ? null : item.cantidadPendiente + ' ' + (result.contexto.unidad || ''),
      'Evaluada en': fecha(item.evaluadaEn), Inicio: fecha(item.inicioEstimado),
      'Finalización nominal': fecha(item.finalizacionEstimada),
      Retraso: item.retrasoSegundos == null ? null : Math.ceil(item.retrasoSegundos / 60) + ' min',
    });
    card.append(title, details);
    const recursos = item.recursosRequeridos;
    const requeridos = recursos.materiales.map(m => m.nombre + ' · ' + m.cantidadRequerida + ' ' + m.unidad);
    if (recursos.personal?.dotacionMinima != null) requeridos.push('Dotación mínima: ' + recursos.personal.dotacionMinima);
    if (recursos.maquinasPorOperacion.length) requeridos.push('Operaciones con cobertura a revisar: ' + recursos.maquinasPorOperacion.length);
    if (recursos.controlesCalidadObligatorios.length) requeridos.push('Controles de calidad obligatorios: ' + recursos.controlesCalidadObligatorios.length);
    list(card, 'Recursos requeridos', requeridos);
    list(card, 'Restricciones incumplidas', Object.values(item.restricciones));
    list(card, 'Datos sin verificar', Object.values(item.datosNoVerificables));
    el('result-options').append(card);
  }
  el('results').hidden = false;
  el('result-title').focus();
  if (!verificarDecision || result.decision) {
    renderDecision(result);
    return;
  }

  try {
    result.decision = await request(base + '/' + result.id + '/decision');
    if (comparacionVisible === result) renderDecision(result);
  } catch (error) {
    if (comparacionVisible === result) el('decision-message').textContent = error.message;
  }
}

decisionForm.addEventListener('submit', async event => {
  event.preventDefault();
  const actual = comparacionVisible;
  if (!actual || decisionForm.hidden || decisionButton.disabled) return;
  const datos = Object.fromEntries(new FormData(decisionForm));
  datos.justificacion = datos.justificacion.trim();
  const message = el('decision-message');
  if (!datos.justificacion) {
    message.textContent = 'Escribe la justificación antes de aprobar.';
    return;
  }

  const url = base + '/' + actual.id + '/decision';
  decisionButton.disabled = true;
  message.textContent = '';
  try {
    actual.decision = await request(url, datos);
    if (comparacionVisible === actual) {
      renderDecision(actual);
      message.textContent = 'Decisión registrada. Queda disponible para su aplicación posterior.';
    }
  } catch (error) {
    if (comparacionVisible !== actual) return;
    message.textContent = error.message;
    if (error.status === 409) {
      try {
        actual.decision = await request(url);
        if (comparacionVisible === actual && actual.decision) renderDecision(actual);
      } catch (consultaError) {
        if (comparacionVisible === actual && consultaError.status === 409) {
          decisionForm.hidden = true;
          message.textContent = consultaError.message;
        }
      }
    }
  } finally {
    if (comparacionVisible === actual) decisionButton.disabled = decisionForm.hidden;
  }
});

el('application-start').addEventListener('input', () => {
  if (el('preview-application').disabled) return;
  vistaAplicacion = null;
  el('confirm-application').hidden = true;
  el('application-details').replaceChildren();
  el('application-status').textContent = '';
});

el('preview-application').addEventListener('click', async () => {
  const actual = comparacionVisible;
  const boton = el('preview-application');
  if (!actual?.decision || boton.hidden || boton.disabled) return;
  const version = ++revisionAplicacion;
  const consultaAplicacion = actual.consultaAplicacion ??= consultarAplicacion(actual);
  vistaAplicacion = null;
  boton.disabled = true;
  el('application-start').disabled = true;
  el('confirm-application').hidden = true;
  el('application-status').textContent = '';
  const detalle = el('application-details');
  detalle.replaceChildren();
  try {
    const inicio = el('application-start').value;
    const inicioSolicitado = inicio ? new Date(inicio).toISOString() : null;
    const parametros = inicioSolicitado ? '?' + new URLSearchParams({inicioSolicitado}) : '';
    const vista = await request(base + '/' + actual.id + '/aplicacion/previsualizacion' + parametros);
    if (!(await consultaAplicacion) || comparacionVisible !== actual || version !== revisionAplicacion) return;
    vistaAplicacion = {...vista, inicioSolicitado};
    mostrarProgramacion(detalle, 'Programación vigente', vista.anterior);
    mostrarProgramacion(detalle, 'Programación propuesta', vista.propuesta);
    list(detalle, 'Comparación aprobada', [
      'Inicio estimado: ' + fecha(vista.inicioAprobado), 'Fin estimado: ' + fecha(vista.finAprobado),
      'Cantidad pendiente al aprobar: ' + (vista.pendienteAprobado ?? 'Sin verificar'),
      'Cantidad pendiente actual: ' + (vista.pendienteActual ?? 'Sin verificar'),
    ]);
    if (vista.maquinas.length) list(detalle, 'Máquinas disponibles por operación', vista.maquinas.map(m =>
      m.operacionId + ' · ' + (m.disponibles.join(', ') || 'Sin máquinas habilitadas')));
    if (vista.materiales.length) list(detalle, 'Reservas verificadas', vista.materiales.map(m =>
      m.nombre + ' · ' + m.cubierta + ' de ' + m.requerida + ' ' + m.unidad));
    mostrarCondiciones(detalle, vista);
    el('confirm-application').disabled = false;
    el('confirm-application').hidden = !vista.confirmacion;
    el('application-status').textContent = vista.confirmacion ? '' : 'La verificación impide aplicar esta alternativa.';
  } catch (error) {
    if (comparacionVisible === actual && version === revisionAplicacion) el('application-status').textContent = error.message;
  } finally {
    if (comparacionVisible === actual && version === revisionAplicacion) {
      boton.disabled = false;
      el('application-start').disabled = false;
    }
  }
});

el('confirm-application').addEventListener('click', async () => {
  const actual = comparacionVisible;
  const boton = el('confirm-application');
  if (!actual?.decision || !vistaAplicacion?.confirmacion || boton.hidden || boton.disabled) return;
  const version = ++revisionAplicacion;
  const {confirmacion, inicioSolicitado} = vistaAplicacion;
  vistaAplicacion = null;
  el('confirm-application').hidden = true;
  el('preview-application').disabled = true;
  el('application-start').disabled = true;
  try {
    const resultado = await request(base + '/' + actual.id + '/aplicacion', {confirmacion, inicioSolicitado});
    if (comparacionVisible === actual && version === revisionAplicacion) mostrarResultadoAplicacion(resultado);
  } catch (error) {
    if (comparacionVisible !== actual || version !== revisionAplicacion) return;
    if (error.result?.cambios) mostrarResultadoAplicacion(error.result);
    else el('application-status').textContent = error.message;
  } finally {
    if (comparacionVisible === actual && version === revisionAplicacion) {
      el('preview-application').disabled = false;
      el('application-start').disabled = el('preview-application').hidden;
    }
  }
});

for (const name of ['orden', 'parada']) input(name).addEventListener('input', cambiarInterrupcion);

el('context').addEventListener('click', async () => {
  const version = cambiarInterrupcion();
  try {
    const ids = contexto();
    const [item, lines] = await Promise.all([
      request(base + '/contexto?' + new URLSearchParams(ids)),
      request('/api/v1/ordenes-produccion/' + ids.ordenId + '/lineas-compatibles?size=100'),
    ]);
    if (version !== revision) return;
    renderContext(item);
    datalist('lines', lines.lineas.filter(line => line.id !== item.lineaAfectadaId), line => line.nombre || line.id);
  } catch (error) {
    if (version === revision) notice(error.message, true);
  }
});

form.addEventListener('submit', async event => {
  event.preventDefault();
  if (el('compare').disabled) return;
  const version = cambiarInterrupcion();
  el('compare').disabled = true;
  try {
    const result = await request(base + '/comparaciones', {
      ...contexto(), alternativas: escenarios().map(readOption),
    });
    if (version !== revision) return;
    const url = new URL(location.href);
    url.searchParams.set('id', result.id);
    history.replaceState(null, '', url);
    await render(result);
    if (version === revision) notice('Comparación guardada.');
  } catch (error) {
    if (version === revision) notice(error.message, true);
  } finally {
    if (version === revision) el('compare').disabled = false;
  }
});

el('add').addEventListener('click', () => add('TRASLADAR_PRODUCCION'));
add('ESPERAR_REPARACION');
add('TRASLADAR_PRODUCCION');
const id = new URLSearchParams(location.search).get('id');
if (id && uuid.test(id)) {
  const version = revision;
  request(base + '/' + id + '/comparacion').then(result => {
    if (version !== revision) return;
    input('orden').value = result.contexto.ordenId;
    input('parada').value = result.contexto.paradaId;
    return render(result, true);
  }).catch(error => {
    if (version === revision) notice(error.message, true);
  });
}
Promise.all([
  request('/api/v1/ordenes-produccion?size=100').then(result => datalist('orders', result.content, item => item.codigo)),
  request('/api/v1/paradas?size=100&sort=inicio,desc').then(result => datalist('stops', result.content, item => item.descripcion)),
]).catch(error => notice(error.message, true));
