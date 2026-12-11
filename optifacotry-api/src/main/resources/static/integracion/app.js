const $ = id => document.getElementById(id);
const base = '/api/v1/integracion/simulada';
const date = value => value ? new Intl.DateTimeFormat('es-BO', {dateStyle:'medium',timeStyle:'medium'}).format(new Date(value)) : 'Sin hora de origen';
function notice(message, error = false) { $('notice').textContent = message; $('notice').className = message ? `notice${error ? ' error' : ''}` : ''; }
async function request(url, options) {
  const response = await fetch(url, {credentials:'same-origin',headers:{Accept:'application/json',...options?.headers},...options});
  const body = await response.json().catch(() => ({}));
  if (!response.ok && response.status !== 422) throw new Error(response.status === 401 ? 'Inicia sesión para consultar la integración.' : response.status === 403 ? 'Se requiere el rol de mantenimiento y acceso al área de la máquina.' : body.detail || `Error HTTP ${response.status}`);
  return body;
}
function line(parent, main, extra, invalid = false) {
  const card = document.createElement('div'); card.className = `message${invalid ? ' invalid' : ''}`;
  const title = document.createElement('strong'); title.textContent = main;
  const detail = document.createElement('small'); detail.textContent = extra;
  card.append(title, detail); parent.append(card);
}
async function loadMachines() {
  try {
    const machines = await request(`${base}/maquinas`);
    $('machine').replaceChildren();
    for (const machine of machines) {
      const option = document.createElement('option'); option.value = machine.id;
      option.textContent = `${machine.nombre || machine.codigo || machine.id} · ${machine.identificadorExterno}`;
      option.dataset.source = machine.fuenteId; option.dataset.external = machine.identificadorExterno;
      $('machine').append(option);
    }
    if (!$('machine').options.length) notice('No hay máquinas activas con fuente e identificador externo en tus áreas.', true);
    await refresh();
  } catch (error) { notice(error.message, true); }
}
let refreshGeneration = 0;
async function refresh() {
  const generation = ++refreshGeneration;
  const id = $('machine').value; if (!id) return;
  const variable = $('query-variable').value.trim();
  try {
    const connection = await request(`${base}/maquinas/${encodeURIComponent(id)}/conexion`);
    if (generation !== refreshGeneration) return;
    $('connection').classList.toggle('stale', connection.comunicacion === 'NO_ACTUALIZADA');
    $('connection').textContent = connection.comunicacion === 'SIN_DATOS'
      ? 'Sin comunicación válida registrada.'
      : `${connection.comunicacion === 'NO_ACTUALIZADA' ? 'Comunicación no actualizada. Se conserva el último dato conocido.' : 'Comunicación actualizada.'} Última recepción válida: ${date(connection.ultimaComunicacionValida)}. Límite: ${connection.tiempoMaximoSilencioSegundos} s.`;
    $('connection-events').replaceChildren();
    if (!connection.eventos.length) $('connection-events').textContent = 'Sin eventos de conexión.';
    for (const event of connection.eventos) line($('connection-events'),
      event.tipo === 'PERDIDA' ? 'Pérdida de comunicación' : 'Comunicación recuperada', date(event.ocurridoEn));
    const history = await request(`${base}/maquinas/${encodeURIComponent(id)}/mensajes`);
    if (generation !== refreshGeneration) return;
    $('history').replaceChildren();
    if (!history.length) $('history').textContent = 'Sin mensajes.';
    for (const item of history) line($('history'), item.valido ?
      `${(item.mediciones || []).map(m => `${m.variable}: ${JSON.stringify(m.valor)} ${m.unidad || ''}`).join(' · ') || item.estado}` : 'Mensaje rechazado',
      `${item.error || 'Válido'} · recibido ${date(item.recibidoEn)} · origen ${date(item.origenEn)}`, !item.valido);
    if (!variable) { $('latest').textContent = 'Ingresa una variable.'; return; }
    const response = await fetch(`${base}/maquinas/${encodeURIComponent(id)}/ultimo-valor?variable=${encodeURIComponent(variable)}`, {credentials:'same-origin'});
    if (generation !== refreshGeneration) return;
    if (response.status === 404) { $('latest').textContent = `Sin valor válido para ${variable}.`; return; }
    if (!response.ok) throw new Error('No se pudo consultar el último valor válido.');
    const latest = await response.json();
    $('latest').textContent = `${variable}: ${JSON.stringify(latest.valor)} ${latest.unidad || ''} · recibido ${date(latest.recibidoEn)} · origen ${date(latest.origenEn)}`;
  } catch (error) { if (generation === refreshGeneration) notice(error.message, true); }
}
$('machine').addEventListener('change', refresh);
$('query-variable').addEventListener('change', refresh);
$('add-measurement').addEventListener('click', () => {
  const row = document.querySelector('.measurement').cloneNode(true);
  for (const input of row.querySelectorAll('input')) input.value = '';
  $('measurements').append(row);
});
$('measurements').addEventListener('click', event => {
  if (event.target.classList.contains('remove-measurement')) event.target.closest('.measurement').remove();
});
$('send-form').addEventListener('submit', async event => {
  event.preventDefault(); $('send').disabled = true; notice('');
  try {
    const option = $('machine').selectedOptions[0];
    const mediciones = Array.from(document.querySelectorAll('.measurement')).map(row => {
      const raw = row.querySelector('.value').value.trim();
      const valor = raw === 'true' ? true : raw === 'false' ? false : raw !== '' && Number.isFinite(Number(raw)) ? Number(raw) : raw;
      return {variable:row.querySelector('.variable').value.trim(),valor,unidad:row.querySelector('.unit').value.trim() || null};
    });
    const token = await request('/api/v1/csrf');
    const data = {fuenteId:option.dataset.source,maquinaId:option.value,identificadorExterno:option.dataset.external,
      mediciones,
      estado:$('state').value || null,origenEn:$('origin').value ? new Date($('origin').value).toISOString() : null};
    const result = await request(`${base}/mensajes`, {method:'POST',headers:{'Content-Type':'application/json',[token.headerName]:token.token},body:JSON.stringify(data)});
    notice(result.valido ? 'Mensaje recibido y guardado.' : `Mensaje registrado como inválido: ${result.error}`, !result.valido);
    await refresh();
  } catch (error) { notice(error.message, true); }
  finally { $('send').disabled = false; }
});
loadMachines();
setInterval(() => { if (document.visibilityState === 'visible') refresh(); }, 10000);
