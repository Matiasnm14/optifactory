const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');

class Elemento {
  constructor() { this.children = []; this.listeners = {}; this.value = ''; this.hidden = false; this._text = ''; }
  set textContent(valor) { this._text = String(valor); this.children = []; }
  get textContent() { return this._text + this.children.map(h => h.textContent).join(''); }
  replaceChildren(...hijos) { this._text = ''; this.children = hijos; }
  append(...hijos) { this.children.push(...hijos); }
  addEventListener(nombre, handler) { this.listeners[nombre] = handler; }
  setAttribute() {}
}
function preparar() {
  const elementos = new Map();
  for (const id of ['busqueda', 'mensaje', 'resultados', 'anterior', 'siguiente', 'buscar', 'pagina', 'ficha', 'detalle']) {
    elementos.set(`#${id}`, new Elemento());
  }
  const pendientes = [];
  const document = { querySelector: id => elementos.get(id), createElement: () => new Elemento() };
  const fetch = url => new Promise((resolve, reject) => pendientes.push({ url, resolve, reject }));
  const contexto = vm.createContext({ document, fetch, URLSearchParams, encodeURIComponent });
  const script = path.join(__dirname, '../../main/resources/static/maquinas.js');
  vm.runInContext(fs.readFileSync(script, 'utf8'), contexto);
  return { elementos, pendientes, contexto };
}
function responder(peticion, datos) { peticion.resolve({ ok: true, json: async () => datos }); }
function pagina(codigo) { return { content: [{ id: codigo, codigo, nombre: codigo, activo: true }], page: { totalElements: 1, number: 0, totalPages: 1 } }; }
function ficha(codigo) { return { maquina: { id: codigo, codigo, nombre: codigo, activo: true }, documentos: [], capacidadesAutorizadas: false }; }

test('descarta resultados de búsquedas que llegan fuera de orden', async () => {
  const { elementos, pendientes, contexto } = preparar();
  const anterior = vm.runInContext('buscar()', contexto);
  const actual = vm.runInContext('buscar()', contexto);
  responder(pendientes[2], pagina('NUEVA')); await actual;
  responder(pendientes[1], pagina('ANTIGUA')); await anterior;
  assert.match(elementos.get('#resultados').textContent, /NUEVA/);
  assert.doesNotMatch(elementos.get('#resultados').textContent, /ANTIGUA/);
});

test('descarta fichas y errores anteriores a la selección más reciente', async () => {
  const { elementos, pendientes, contexto } = preparar();
  const anterior = vm.runInContext("abrir('A')", contexto);
  const actual = vm.runInContext("abrir('B')", contexto);
  responder(pendientes[2], ficha('MAQUINA-B')); await actual;
  responder(pendientes[1], ficha('MAQUINA-A')); await anterior;
  assert.match(elementos.get('#detalle').textContent, /MAQUINA-B/);
  assert.doesNotMatch(elementos.get('#detalle').textContent, /MAQUINA-A/);
  const errorAnterior = vm.runInContext("abrir('C')", contexto);
  const ultima = vm.runInContext("abrir('D')", contexto);
  responder(pendientes.at(-1), ficha('MAQUINA-D')); await ultima;
  pendientes.find(p => p.url.endsWith('/C/ficha')).reject(new Error('Error antiguo')); await errorAnterior;
  assert.match(elementos.get('#detalle').textContent, /MAQUINA-D/);
  assert.doesNotMatch(elementos.get('#detalle').textContent, /Error antiguo/);
});
