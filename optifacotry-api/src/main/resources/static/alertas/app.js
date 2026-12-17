const el = id => document.getElementById(id);
const base = '/api/v1/alertas';
const origins = {PARADA_MAQUINA: 'Parada de máquina', PERDIDA_CONEXION: 'Pérdida de conexión'};
const states = {ABIERTA: 'Abierta', RECONOCIDA: 'Reconocida', CERRADA: 'Cerrada'};
const severity = {ALTA: 'Alta', MEDIA: 'Media'};
const date = new Intl.DateTimeFormat('es-BO', {dateStyle: 'medium', timeStyle: 'short'});
let page = 0;
let selected;
let listRevision = 0;
let detailRevision = 0;
let historyPage = 0;
let busy = false;
let uncertain = false;

function notice(message = '', error = false) {
  el('notice').textContent = message;
  el('notice').className = message ? (error ? 'notice error' : 'notice') : '';
}

async function request(url, command) {
  const options = {headers: {Accept: 'application/json'}};
  if (command) {
    const csrf = await request('/api/v1/csrf');
    options.method = 'POST';
    options.headers[csrf.headerName] = csrf.token;
    if (command.body) {
      options.headers['Content-Type'] = 'application/json';
      options.body = JSON.stringify(command.body);
    }
  }
  const response = await fetch(url, options);
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    const message = response.status === 401 ? 'Inicia sesión para consultar tus alertas.' :
      response.status === 404 ? 'La alerta ya no está disponible.' : result.detail || 'No se pudo completar la solicitud (' + response.status + ').';
    throw Object.assign(new Error(message), {status: response.status});
  }
  return result;
}

const resource = item => item.detalle?.recurso || item.maquinaId || item.lineaId || 'Recurso sin identificar';
const stamp = value => value ? date.format(new Date(value)) : 'Sin fecha';

function markSelected() {
  for (const button of el('alerts').querySelectorAll('button')) {
    if (button.dataset.id === selected) button.setAttribute('aria-current', 'true');
    else button.removeAttribute('aria-current');
  }
}

async function loadAlerts(number = page) {
  const revision = ++listRevision;
  try {
    const result = await request(base + '?page=' + number);
    if (revision !== listRevision) return;
    page = result.page.number;
    el('alerts').replaceChildren();
    for (const item of result.content) {
      const row = document.createElement('li');
      const button = document.createElement('button');
      button.type = 'button';
      button.dataset.id = item.id;
      button.textContent = origins[item.origen] + ' · ' + resource(item);
      const meta = document.createElement('span');
      meta.textContent = [stamp(item.creadaEn), 'Gravedad ' + severity[item.gravedad], states[item.estado]].join(' · ');
      button.append(meta);
      button.addEventListener('click', () => loadDetail(item.id, true));
      row.append(button);
      el('alerts').append(row);
    }
    if (!result.content.length) {
      const empty = document.createElement('li');
      empty.textContent = 'No hay alertas disponibles en tus áreas.';
      el('alerts').append(empty);
    }
    markSelected();
    el('pages').hidden = result.page.totalPages < 2;
    el('page').textContent = 'Página ' + (page + 1) + ' de ' + result.page.totalPages;
    el('previous').disabled = page === 0;
    el('next').disabled = page + 1 >= result.page.totalPages;
  } catch (error) {
    if (revision === listRevision) notice(error.message, true);
  }
}

function line(text) {
  const item = document.createElement('li');
  item.textContent = text;
  el('history').append(item);
}

function renderDetail(item) {
  el('prompt').hidden = true;
  el('detail').hidden = false;
  el('title').textContent = origins[item.origen];
  el('metadata').replaceChildren();
  for (const [label, value] of Object.entries({
    Recurso: resource(item), Fecha: stamp(item.creadaEn), Gravedad: severity[item.gravedad], Estado: states[item.estado],
    'Reconocimiento': item.reconocidoEn ? stamp(item.reconocidoEn) + ' · ' + item.reconocidoPor : null,
    'Cierre': item.cerradoEn ? stamp(item.cerradoEn) + ' · ' + item.cerradoPor : null,
    'Resultado': item.resultadoCierre,
  })) {
    if (!value) continue;
    const title = document.createElement('dt');
    const data = document.createElement('dd');
    title.textContent = label;
    data.textContent = value;
    el('metadata').append(title, data);
  }
  el('recognize').hidden = item.estado !== 'ABIERTA';
  el('action').hidden = item.estado !== 'RECONOCIDA';
  el('close').hidden = item.estado !== 'RECONOCIDA';
}

async function loadHistory(id, number, revision) {
  const result = await request(base + '/' + id + '/acciones?page=' + number);
  if (revision !== detailRevision || id !== selected) return;
  if (number === 0) el('history').replaceChildren();
  for (const item of result.content) {
    line(stamp(item.realizadaEn) + ' · ' + item.descripcion + ' · ' + item.responsableId);
  }
  if (!result.content.length && number === 0) line('Todavía no hay acciones registradas.');
  historyPage = result.page.number;
  el('more').hidden = historyPage + 1 >= result.page.totalPages;
}

async function loadDetail(id, focus = false) {
  if ((uncertain || busy) && selected && selected !== id) {
    notice(uncertain ? 'Actualiza la alerta actual y revisa su historial antes de seleccionar otra.' : 'Espera a que termine la operación actual.', true);
    return false;
  }
  const revision = ++detailRevision;
  if (selected !== id) {
    el('action').reset();
    el('close').reset();
  }
  selected = id;
  markSelected();
  el('detail').hidden = true;
  el('prompt').hidden = false;
  el('prompt').textContent = 'Consultando alerta…';
  try {
    const item = await request(base + '/' + id);
    if (revision !== detailRevision) return;
    el('history').replaceChildren();
    el('more').hidden = true;
    renderDetail(item);
    if (focus) el('title').focus();
    await loadHistory(id, 0, revision);
    return revision === detailRevision && id === selected;
  } catch (error) {
    if (revision !== detailRevision) return;
    if (el('detail').hidden) el('prompt').textContent = 'Selecciona una alerta para ver su atención.';
    notice(error.message, true);
    return false;
  }
}

async function execute(path, message, form) {
  if (busy || uncertain || !selected) return;
  const id = selected;
  const body = form ? Object.fromEntries(new FormData(form)) : undefined;
  busy = true;
  const buttons = [el('recognize'), el('action').querySelector('button'), el('close').querySelector('button')];
  for (const button of buttons) button.disabled = true;
  notice();
  try {
    await request(base + '/' + id + '/' + path, {body});
    if (id === selected) {
      form?.reset();
      notice(message);
      await loadDetail(id);
    }
    await loadAlerts();
  } catch (error) {
    if (!error.status || error.status === 401 || error.status >= 500) {
      uncertain = true;
      notice('No se confirmó el resultado. Actualiza la alerta y revisa su historial antes de volver a intentar.', true);
    } else notice(error.message, true);
  } finally {
    busy = false;
    for (const button of buttons) button.disabled = uncertain;
  }
}

el('reload').addEventListener('click', async () => {
  notice();
  await loadAlerts();
  if (selected && await loadDetail(selected)) {
    if (uncertain) notice('Revisa el estado y el historial actualizados antes de continuar.');
    uncertain = false;
    for (const button of [el('recognize'), el('action').querySelector('button'), el('close').querySelector('button')]) button.disabled = false;
  }
});
el('previous').addEventListener('click', () => loadAlerts(page - 1));
el('next').addEventListener('click', () => loadAlerts(page + 1));
el('more').addEventListener('click', async () => {
  el('more').disabled = true;
  try {
    await loadHistory(selected, historyPage + 1, detailRevision);
  } catch (error) {
    notice(error.message, true);
  } finally {
    el('more').disabled = false;
  }
});
el('recognize').addEventListener('click', () => execute('reconocer', 'Alerta reconocida.'));
el('action').addEventListener('submit', event => {
  event.preventDefault();
  execute('acciones', 'Acción registrada.', event.currentTarget);
});
el('close').addEventListener('submit', event => {
  event.preventDefault();
  execute('cerrar', 'Alerta cerrada.', event.currentTarget);
});
loadAlerts();
