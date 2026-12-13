const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const vm = require('node:vm');

const script = readFileSync(join(__dirname, '../../main/resources/static/alternativas-operativas/app.js'), 'utf8');
const id = '00000000-0000-0000-0000-000000000001';
const ordenId = '00000000-0000-0000-0000-000000000002';
const paradaId = '00000000-0000-0000-0000-000000000003';
const nuevaParada = '00000000-0000-0000-0000-000000000004';

class Elemento {
  constructor() {
    this.children = [];
    this.listeners = {};
    this.fields = new Map();
    this.elements = { namedItem: name => {
      if (!this.fields.has(name)) this.fields.set(name, new Elemento());
      return this.fields.get(name);
    } };
    this.hidden = true;
    this.value = '';
  }
  addEventListener(name, listener) { this.listeners[name] = listener; }
  replaceChildren(...children) { this.children = children; }
  append(...children) { this.children.push(...children); }
  querySelector(selector) { return this.elements.namedItem(selector); }
  querySelectorAll() { return this.children; }
  closest() { return this; }
  cloneNode() { return new Elemento(); }
  focus() {}
  reset() { for (const field of this.fields.values()) field.value = ''; }
}

function pagina() {
  const nodes = new Map();
  const document = {
    getElementById(name) {
      if (!nodes.has(name)) nodes.set(name, new Elemento());
      return nodes.get(name);
    },
    createElement: () => new Elemento(),
  };
  document.getElementById('option').content = {firstElementChild: new Elemento()};
  const location = new URL('http://local/alternativas-operativas/?id=' + id);
  const history = {replaceState: (_state, _unused, url) => { location.href = url; }};
  const requests = [];
  const fetch = (url, options) => new Promise(resolve => requests.push({ url, options, resolve }));
  const Option = function (text, value) { this.textContent = text; this.value = value; };
  vm.runInNewContext(script, { document, location, history, fetch, Option, URL, URLSearchParams });
  const el = document.getElementById;
  for (const request of requests.filter(item => item.url.includes('size=100'))) {
    request.resolve({ status: 200, ok: true, json: async () => ({content: []}) });
  }
  async function responder(path, status, body) {
    const index = requests.findIndex(request => request.url.includes(path));
    assert.ok(index >= 0, 'Solicitud esperada: ' + path);
    requests.splice(index, 1)[0].resolve({ status, ok: status < 300, json: async () => body });
    await new Promise(resolve => setImmediate(resolve));
  }
  return { el, location, requests, responder };
}

function comparacion() {
  return {
    id, contexto: {ordenId, paradaId, descripcionParada: 'Primera interrupción'},
    alternativas: [{id: 'esperar', nombre: 'Esperar', recursosRequeridos: {
      materiales: [], maquinasPorOperacion: [], controlesCalidadObligatorios: [],
    }, restricciones: {}, datosNoVerificables: {}}],
    decision: null,
  };
}

test('consultar otra interrupción borra la comparación y bloquea el formulario anterior', async () => {
  const { el, location, requests, responder } = pagina();
  await responder('/comparacion', 200, comparacion());
  await responder('/decision', 204);
  const form = el('decision-form');
  const justificacion = form.elements.namedItem('justificacion');
  assert.equal(form.hidden, false);
  justificacion.value = 'Texto de la primera interrupción';

  el('comparison').elements.namedItem('parada').value = nuevaParada;
  const consulta = el('context').listeners.click();
  assert.equal(el('results').hidden, true);
  assert.equal(form.hidden, true);
  assert.equal(form.querySelector('button').disabled, true);
  assert.equal(justificacion.value, '');
  assert.equal(location.searchParams.has('id'), false);
  await form.listeners.submit({ preventDefault() {} });
  assert.equal(requests.some(item => item.url.endsWith('/decision')), false);
  await responder('/contexto?', 200, {descripcionParada: 'Segunda interrupción'});
  await responder('/lineas-compatibles', 200, {lineas: []});
  await consulta;
  assert.equal(el('results').hidden, true);
  assert.ok(el('affected').children.some(child => child.textContent === 'Segunda interrupción'));
});

test('una respuesta de una evaluación anterior no reactiva la aprobación', async () => {
  const { el, responder } = pagina();
  await responder('/comparacion', 200, comparacion());
  const parada = el('comparison').elements.namedItem('parada');
  parada.value = nuevaParada;
  parada.listeners.input();
  await responder('/decision', 204);
  assert.equal(el('results').hidden, true);
  assert.equal(el('decision-form').hidden, true);
});

test('la comparación histórica sigue visible, con el motivo y la aprobación oculta', async () => {
  const { el, responder } = pagina();
  await responder('/comparacion', 200, comparacion());
  const detail = 'La decisión registrada está incompleta o es inconsistente.';
  await responder('/decision', 409, {detail});
  assert.equal(el('results').hidden, false);
  assert.equal(el('decision-form').hidden, true);
  assert.equal(el('decision-message').textContent, detail);
});
