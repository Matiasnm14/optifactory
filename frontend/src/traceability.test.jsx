import assert from 'node:assert/strict';
import test from 'node:test';
import { renderToStaticMarkup as render } from 'react-dom/server';
import { LotPage, TraceDetail } from './traceability.jsx';

test('pagina los lotes y distingue códigos repetidos o ausentes', () => {
  const result = {
    content: [{ id: '1', codigo: 'Único' }, { id: '2', codigo: 'Repetido', duplicado: true }, { id: '3' }],
    page: { number: 0, totalPages: 3 },
  };
  const html = render(<LotPage result={result} id="2" />);
  assert.match(html, />Único</);
  assert.match(html, /Repetido · 2/);
  assert.match(html, />3</);
  assert.match(html, /Página 1 de 3/);
  assert.match(html, /disabled="">Anterior/);
  assert.match(html, /<button>Siguiente/);
});

const trace = {
  lote: { codigo: 'PT-7' }, origen: null, maquinas: [], materiales: [], usos: [], productosAfectados: [],
  calidad: { inspecciones: [], incidencias: [] }, faltantes: ['Consumos de materiales fuera de tu ámbito (1).'],
};

test('muestra faltantes y distingue bloqueos vigentes, levantados y sin verificar', () => {
  const incidencias = ['VIGENTE', 'LEVANTADO', 'NO_VERIFICADO'].map((estadoBloqueo, id) =>
    ({ id, tipo: 'BLOQUEO', alcance: 'LOTE', estadoBloqueo, cantidadVigente: [3, 0, null][id], unidad: 'kg' }));
  const html = render(<TraceDetail data={{ ...trace, calidad: { inspecciones: [], incidencias } }} />);
  assert.ok(html.includes(trace.faltantes[0]));
  assert.match(html, /Vigente.*Cantidad vigente 3 kg/);
  assert.match(html, /Levantado.*Cantidad vigente 0 kg/);
  assert.match(html, /No verificado/);
  assert.equal(html.match(/Cantidad vigente/g).length, 2);
});

test('permite seguir el material y el producto y muestra el alcance de la inspección', () => {
  const html = render(<TraceDetail data={{ ...trace,
    materiales: [{ loteId: 'insumo', movimientoId: 'salida', cantidadNeta: 5, unidad: 'kg' }],
    productosAfectados: [{ loteId: 'producto' }],
    calidad: { incidencias: [], inspecciones: [{ id: 'control', alcance: 'ORDEN' }] },
  }} />);
  assert.ok(html.includes('href="#personal/insumo"'));
  assert.ok(html.includes('href="#personal/producto"'));
  assert.match(html, /Inspección de orden/);
});

test('distingue la fabricación registrada de la asignación actual de la orden', () => {
  const origen = { ordenId: 'orden', lineaId: 'linea', linea: 'Corte', fuenteLinea: 'REGISTRO_PRODUCCION' };
  const detalle = fuenteLinea => render(<TraceDetail data={{ ...trace, origen: { ...origen, fuenteLinea } }} />);
  assert.match(detalle('REGISTRO_PRODUCCION'), /Línea de fabricación · Corte/);
  const actual = detalle('ASIGNACION_ACTUAL');
  assert.match(actual, /Asignación actual de la orden · Corte/);
  assert.doesNotMatch(actual, /Línea de fabricación/);
});

test('los códigos invisibles dejan el identificador en el selector, el título y ambos enlaces', () => {
  for (const codigo of ['   ', '\t\u00a0', '\u200b\u200d', '\u2800', null]) {
    const result = { content: [{ codigo, id: 'opcion', duplicado: true }], page: { totalPages: 1 } };
    assert.match(render(<LotPage result={result} />), />opcion<\/option>/);
    const html = render(<TraceDetail data={{ ...trace, lote: { id: 'origen', codigo },
      materiales: [{ loteId: 'insumo', codigoLote: codigo, movimientoId: 'm' }],
      productosAfectados: [{ loteId: 'destino', codigo }],
    }} />);
    assert.match(html, /<h3>origen<\/h3>/);
    assert.match(html, /href="#personal\/insumo">insumo<\/a>/);
    assert.match(html, /href="#personal\/destino">destino<\/a>/);
  }
});

test('distingue con el identificador los códigos que coinciden al recortar los bordes', () => {
  const result = {
    content: [{ id: 'uno', codigo: '  LT-7', duplicado: true }, { id: 'dos', codigo: 'LT-7\t\u00a0', duplicado: true }],
    page: { number: 0, totalPages: 1 },
  };
  const html = render(<LotPage result={result} />);
  assert.match(html, />LT-7 · uno<\/option>/);
  assert.match(html, />LT-7 · dos<\/option>/);
});
