export const rutaListado = '/ordenes-produccion/';

const filtros = ['identificador', 'estado', 'productoId', 'lineaId', 'prioridad', 'fechaObjetivoDesde', 'fechaObjetivoHasta'];
const numero = new Intl.NumberFormat('es-BO', {maximumSignificantDigits: 17});
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function esUuid(valor) {
  return uuid.test(valor);
}

export function filtrosDe(origen) {
  const parametros = new URLSearchParams();
  for (const nombre of filtros) {
    const valor = origen.get(nombre)?.trim();
    if (valor) parametros.set(nombre, valor);
  }
  return parametros;
}

export function paginaDe(origen) {
  const valor = origen.get('page');
  if (!/^\d+$/.test(valor)) return 0;
  const pagina = Number(valor);
  return pagina <= 2147483647 ? pagina : 0;
}

export function conContexto(ruta, criterios, pagina) {
  const parametros = new URLSearchParams(criterios);
  if (pagina > 0) parametros.set('page', pagina);
  return parametros.size ? `${ruta}?${parametros}` : ruta;
}

export function codigoDe(orden) {
  return orden.codigo || orden.id;
}

export function datosDe(orden) {
  return [
    ['Producto', orden.productoNombre || 'Sin producto'],
    ['Cantidad objetivo', orden.cantidadObjetivo == null ? 'Sin cantidad' : numero.format(orden.cantidadObjetivo)],
    ['Estado', etiqueta(orden.estado, 'Sin estado')],
    ['Prioridad', etiqueta(orden.prioridad, 'Sin prioridad')],
    ['Línea', orden.lineaNombre || (orden.lineaId ? 'Sin nombre disponible' : 'Sin asignar')],
    ['Fecha objetivo', fechaCalendario(orden.fechaObjetivo)],
  ];
}

function etiqueta(valor, respaldo) {
  const texto = valor?.replace(/[_\s]+/g, ' ').trim().toLocaleLowerCase('es-BO');
  if (!texto) return respaldo;
  return texto[0].toLocaleUpperCase('es-BO') + texto.slice(1);
}

function fechaCalendario(valor) {
  if (!valor) return 'Sin fecha';
  const [anio, mes, dia] = valor.split('-');
  return `${dia}/${mes}/${anio}`;
}
