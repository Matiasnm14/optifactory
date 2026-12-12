const element = id => document.getElementById(id);
const base = '/api/v1/integracion/simulada/ordenes';
const labels = {
  PENDIENTE_DE_ENVIO: 'Pendiente de envío',
  ENVIADA: 'Enviada · en espera de confirmación',
  RECIBIDA: 'Recibida por la fuente',
  RECHAZADA: 'Rechazada',
  SIN_CONFIRMACION: 'Sin confirmación',
};
const formatDate = new Intl.DateTimeFormat('es-BO', {dateStyle: 'medium', timeStyle: 'medium'});
let page = 0;
let selected = null;
let poll;
let historyRequest = 0;
let preparing = false;
let loadingOrders = false;

function notice(message, error = false) {
  element('notice').textContent = message;
  element('notice').className = message ? (error ? 'notice error' : 'notice') : '';
}

async function request(url, body) {
  const options = {headers: {Accept: 'application/json'}};
  if (body) {
    const csrf = await request('/api/v1/csrf');
    options.method = 'POST';
    options.headers['Content-Type'] = 'application/json';
    options.headers[csrf.headerName] = csrf.token;
    options.body = JSON.stringify(body);
  }
  const response = await fetch(url, options);
  const result = await response.json().catch(() => ({}));
  if (response.status === 401) throw new Error('Inicia sesión para consultar los envíos.');
  if (response.status === 403) throw new Error('Se requiere el rol de supervisión de producción y acceso al área.');
  if (!response.ok) throw new Error(result.detail || 'No se pudo completar la solicitud. HTTP ' + response.status);
  return result;
}

function option(value, label) {
  const item = document.createElement('option');
  item.value = value;
  item.textContent = label;
  return item;
}

function updatePrepare() {
  element('prepare').disabled = preparing || loadingOrders || !element('machine').value || !element('order').value;
}

async function loadOrders(number) {
  loadingOrders = true;
  updatePrepare();
  element('previous').disabled = true;
  element('next').disabled = true;
  try {
    const result = await request('/api/v1/ordenes-produccion?sort=codigo&sort=id&page=' + number);
    page = result.page.number;
    element('order').replaceChildren(option('', 'Selecciona una orden'));
    for (const order of result.content) {
      if (order.codigo && order.versionId && order.cantidadObjetivo > 0 && order.fechaObjetivo) {
        element('order').append(option(order.id, order.codigo + ' · ' + order.cantidadObjetivo));
      }
    }
    element('pagination').hidden = result.page.totalPages <= 1;
    element('previous').disabled = page === 0;
    element('next').disabled = page + 1 >= result.page.totalPages;
    if (element('order').options.length === 1) {
      notice('Esta página no contiene órdenes con los datos requeridos para simular un envío.');
    }
  } catch (error) {
    notice(error.message, true);
  } finally {
    loadingOrders = false;
    updatePrepare();
  }
}

function selectPending(item) {
  selected = item;
  element('send-form').hidden = !item;
  element('selected-order').textContent = item ? item.contenido.codigo + ' · ' + item.correlacion : '';
}

function renderHistory(items) {
  const history = element('history');
  history.replaceChildren();
  if (!items.length) history.textContent = 'Todavía no hay envíos para esta máquina.';
  for (const item of items) {
    const card = document.createElement('article');
    card.className = item.estado === 'RECHAZADA' ? 'message invalid' : 'message';
    const title = document.createElement('strong');
    title.textContent = item.contenido.codigo + ' · ' + labels[item.estado];
    card.append(title);
    const details = ['Correlación ' + item.correlacion];
    if (item.motivo) details.push('Motivo del rechazo: ' + item.motivo);
    if (item.estado === 'RECIBIDA') details.push('Confirmación de recepción únicamente.');
    const timestamp = item.respondidoEn || (item.estado === 'SIN_CONFIRMACION' ? item.venceEn : item.enviadoEn) || item.creadoEn;
    details.push(formatDate.format(new Date(timestamp)));
    for (const detail of details) {
      const text = document.createElement('small');
      text.textContent = detail;
      card.append(text);
    }
    if (item.estado === 'PENDIENTE_DE_ENVIO') {
      const button = document.createElement('button');
      button.type = 'button';
      button.textContent = 'Seleccionar envío pendiente';
      button.addEventListener('click', () => {
        selectPending(item);
        element('scenario').focus();
      });
      card.append(button);
    }
    history.append(card);
  }
}

async function refreshHistory() {
  clearTimeout(poll);
  const version = ++historyRequest;
  const machine = element('machine').value;
  if (!machine) {
    element('history').textContent = 'Selecciona una máquina.';
    return;
  }
  try {
    const items = await request(base + '/maquinas/' + machine);
    if (version !== historyRequest) return;
    renderHistory(items);
    if (items.some(item => item.estado === 'ENVIADA')) poll = setTimeout(refreshHistory, 2000);
  } catch (error) {
    if (version === historyRequest) notice(error.message, true);
  }
}

async function loadMachines() {
  const machines = await request(base + '/maquinas');
  element('machine').replaceChildren(option('', 'Selecciona una máquina'));
  for (const machine of machines) {
    element('machine').append(option(machine.id, (machine.nombre || machine.codigo || machine.id) + ' · ' + machine.identificadorExterno));
  }
  if (machines.length === 1) element('machine').selectedIndex = 1;
  if (!machines.length) notice('No hay máquinas simuladas disponibles en tus áreas.');
  updatePrepare();
  await refreshHistory();
}

element('machine').addEventListener('change', () => {
  selectPending(null);
  element('history').textContent = 'Consultando envíos…';
  updatePrepare();
  refreshHistory();
});
element('order').addEventListener('change', updatePrepare);
element('previous').addEventListener('click', () => loadOrders(page - 1));
element('next').addEventListener('click', () => loadOrders(page + 1));
element('scenario').addEventListener('change', () => {
  const showReason = element('scenario').value === 'RECHAZO';
  element('reason-label').hidden = !showReason;
  if (!showReason) element('reason').value = '';
});
element('prepare-form').addEventListener('submit', async event => {
  event.preventDefault();
  if (preparing || loadingOrders) return;
  preparing = true;
  updatePrepare();
  element('machine').disabled = true;
  notice('');
  try {
    const item = await request(base, {ordenId: element('order').value, maquinaId: element('machine').value});
    selectPending(item);
    element('scenario').focus();
    await refreshHistory();
  } catch (error) {
    notice(error.message, true);
  } finally {
    preparing = false;
    element('machine').disabled = false;
    updatePrepare();
  }
});
element('send-form').addEventListener('submit', async event => {
  event.preventDefault();
  if (!selected) return;
  const sendingId = selected.id;
  element('send').disabled = true;
  notice('');
  try {
    const item = await request(base + '/' + sendingId + '/enviar', {
      escenario: element('scenario').value,
      motivo: element('reason').value.trim() || null,
    });
    if (selected?.id === sendingId) {
      selectPending(null);
      if (item.estado !== 'ENVIADA') notice(labels[item.estado]);
    }
    await refreshHistory();
  } catch (error) {
    notice(error.message, true);
  } finally {
    element('send').disabled = false;
  }
});

loadMachines().then(() => loadOrders(0)).catch(error => notice(error.message, true));
