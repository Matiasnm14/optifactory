const form = document.querySelector('#busqueda');
const mensaje = document.querySelector('#mensaje');
const resultados = document.querySelector('#resultados');
const anterior = document.querySelector('#anterior');
const siguiente = document.querySelector('#siguiente');
let pagina = 0;
let busqueda = '';
let ultimaBusqueda = 0;
let ultimaFicha = 0;

function texto(valor) { return valor === null || valor === undefined || valor === '' ? 'No registrado' : String(valor); }
function estado(valor) { return valor === true ? 'Activa' : valor === false ? 'Desactivada' : 'No registrado'; }
async function leer(url) {
  const respuesta = await fetch(url);
  if (!respuesta.ok) throw new Error(respuesta.status === 404 ? 'La máquina no está disponible.' : 'No se pudo completar la consulta.');
  return respuesta.json();
}
async function buscar() {
  const solicitud = ++ultimaBusqueda;
  mensaje.textContent = 'Consultando…';
  resultados.replaceChildren();
  anterior.disabled = siguiente.disabled = true;
  try {
    const params = new URLSearchParams({ buscar: busqueda, page: String(pagina), size: '20', sort: 'codigo,asc' });
    const datos = await leer(`/api/v1/maquinas?${params}`);
    if (solicitud !== ultimaBusqueda) return;
    for (const maquina of datos.content || []) {
      const fila = document.createElement('tr');
      for (const valor of [maquina.codigo, maquina.nombre, estado(maquina.activo)]) {
        const celda = document.createElement('td'); celda.textContent = texto(valor); fila.append(celda);
      }
      const celda = document.createElement('td'); const boton = document.createElement('button');
      boton.type = 'button'; boton.textContent = 'Abrir ficha'; boton.addEventListener('click', () => abrir(maquina.id));
      celda.append(boton); fila.append(celda); resultados.append(fila);
    }
    const info = datos.page;
    mensaje.textContent = info.totalElements ? `${info.totalElements} máquina(s) encontradas.` : 'No se encontraron máquinas.';
    document.querySelector('#pagina').textContent = `Página ${info.number + 1} de ${Math.max(1, info.totalPages)}`;
    anterior.disabled = info.number <= 0; siguiente.disabled = info.number + 1 >= info.totalPages;
  } catch (error) { if (solicitud === ultimaBusqueda) mensaje.textContent = error.message; }
}
function campo(lista, titulo, valor) {
  const dt = document.createElement('dt'); dt.textContent = titulo;
  const dd = document.createElement('dd'); dd.textContent = texto(valor); lista.append(dt, dd);
}

function antecedentes(detalle, id, tipo, titulo, descripcion) {
  const seccion = document.createElement('section');
  const encabezado = document.createElement('h3'); encabezado.textContent = titulo;
  const mensajeSeccion = document.createElement('p'); mensajeSeccion.setAttribute('role', 'status');
  const lista = document.createElement('ul');
  const anterior = document.createElement('button'); anterior.type = 'button'; anterior.textContent = 'Anterior';
  const siguiente = document.createElement('button'); siguiente.type = 'button'; siguiente.textContent = 'Siguiente';
  const paginaTexto = document.createElement('span');
  let paginaActual = 0;
  async function cargar() {
    anterior.disabled = siguiente.disabled = true;
    mensajeSeccion.textContent = 'Consultando…'; lista.replaceChildren();
    try {
      const params = new URLSearchParams({ page: String(paginaActual), size: '20' });
      const datos = await leer(`/api/v1/maquinas/${encodeURIComponent(id)}/antecedentes/${tipo}?${params}`);
      for (const item of datos.content || []) {
        const elemento = document.createElement('li'); elemento.textContent = descripcion(item); lista.append(elemento);
      }
      const info = datos.page;
      mensajeSeccion.textContent = info.totalElements ? `${info.totalElements} registro(s).` : 'Sin antecedentes registrados.';
      paginaTexto.textContent = ` Página ${info.number + 1} de ${Math.max(1, info.totalPages)} `;
      anterior.disabled = info.number === 0; siguiente.disabled = info.number + 1 >= info.totalPages;
    } catch (error) { mensajeSeccion.textContent = error.message; }
  }
  anterior.addEventListener('click', () => { if (paginaActual > 0) { paginaActual--; cargar(); } });
  siguiente.addEventListener('click', () => { paginaActual++; cargar(); });
  seccion.append(encabezado, mensajeSeccion, lista, anterior, paginaTexto, siguiente);
  detalle.append(seccion); cargar();
}
async function abrir(id) {
  const solicitud = ++ultimaFicha;
  const panel = document.querySelector('#ficha'); const detalle = document.querySelector('#detalle');
  panel.hidden = false; detalle.textContent = 'Cargando ficha…';
  try {
    const ficha = await leer(`/api/v1/maquinas/${encodeURIComponent(id)}/ficha`);
    if (solicitud !== ultimaFicha) return;
    const m = ficha.maquina; detalle.replaceChildren();
    const lista = document.createElement('dl');
    for (const [nombre, valor] of [['Código', m.codigo], ['Nombre', m.nombre], ['Identificador', m.id],
      ['Ubicación', m.ubicacion], ['Línea', ficha.nombreLinea], ['Área', ficha.areaId],
      ['Estado administrativo', estado(m.activo)],
      ['Último estado operativo registrado', ficha.ultimoEstadoRegistrado?.estado],
      ['Estado operativo recibido en', ficha.ultimoEstadoRegistrado?.recibidoEn], ['Características', m.caracteristicas],
      ['Identificador externo', m.identificadorExterno], ['Fuente', m.fuenteId]]) campo(lista, nombre, valor);
    detalle.append(lista);
    const encabezado = document.createElement('h3'); encabezado.textContent = 'Capacidades'; detalle.append(encabezado);
    const capacidades = document.createElement('ul');
    if (!ficha.capacidadesAutorizadas) { const li = document.createElement('li'); li.textContent = 'Sin autorización para consultar capacidades.'; capacidades.append(li); }
    else if (!ficha.capacidades.length) { const li = document.createElement('li'); li.textContent = 'Sin capacidades registradas.'; capacidades.append(li); }
    else for (const c of ficha.capacidades) { const li = document.createElement('li'); li.textContent = `Operación ${texto(c.operacionId)}: ${texto(c.capacidadCantidad)} ${texto(c.capacidadUnidad)} / ${texto(c.capacidadPeriodoSegundos)} s`; capacidades.append(li); }
    detalle.append(capacidades);
    const tituloDocs = document.createElement('h3'); tituloDocs.textContent = 'Documentos'; detalle.append(tituloDocs);
    const docs = document.createElement('ul');
    if (!ficha.documentos.length) { const li = document.createElement('li'); li.textContent = 'Sin documentos registrados.'; docs.append(li); }
    else for (const d of ficha.documentos) { const li = document.createElement('li'); li.textContent = `${texto(d.nombre)} — ${texto(d.archivo)}`; docs.append(li); }
    detalle.append(docs);
    antecedentes(detalle, id, 'paradas', 'Fallas y paradas', p =>
      `Inicio: ${texto(p.inicio)}; fin: ${texto(p.fin)}; descripción: ${texto(p.descripcion)}; causa: ${texto(p.causa)}`);
    antecedentes(detalle, id, 'intervenciones', 'Intervenciones de mantenimiento', i =>
      `Estado: ${texto(i.estado)}; inicio: ${texto(i.inicioIndisponibilidad)}; fin: ${texto(i.finIndisponibilidad)}; diagnóstico: ${texto(i.diagnostico)}; actividades: ${texto(i.actividades)}; resultado: ${texto(i.resultado)}; verificación: ${texto(i.verificacion)}`);
  } catch (error) { if (solicitud === ultimaFicha) detalle.textContent = error.message; }
}
form.addEventListener('submit', event => {
  event.preventDefault(); busqueda = document.querySelector('#buscar').value.trim(); pagina = 0;
  ultimaFicha++; document.querySelector('#ficha').hidden = true; buscar();
});
anterior.addEventListener('click', () => { if (pagina > 0) { pagina--; buscar(); } });
siguiente.addEventListener('click', () => { pagina++; buscar(); });
buscar();
