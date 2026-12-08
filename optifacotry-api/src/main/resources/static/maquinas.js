const form = document.querySelector('#busqueda');
const mensaje = document.querySelector('#mensaje');
const resultados = document.querySelector('#resultados');
const anterior = document.querySelector('#anterior');
const siguiente = document.querySelector('#siguiente');
let pagina = 0;
let busqueda = '';

function texto(valor) { return valor === null || valor === undefined || valor === '' ? 'No registrado' : String(valor); }
function estado(valor) { return valor === true ? 'Activa' : valor === false ? 'Desactivada' : 'No registrado'; }
async function leer(url) {
  const respuesta = await fetch(url);
  if (!respuesta.ok) throw new Error(respuesta.status === 404 ? 'La máquina no está disponible.' : 'No se pudo completar la consulta.');
  return respuesta.json();
}
async function buscar() {
  mensaje.textContent = 'Consultando…';
  resultados.replaceChildren();
  anterior.disabled = siguiente.disabled = true;
  try {
    const params = new URLSearchParams({ buscar: busqueda, page: String(pagina), size: '20', sort: 'codigo,asc' });
    const datos = await leer(`/api/v1/maquinas?${params}`);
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
  } catch (error) { mensaje.textContent = error.message; }
}
function campo(lista, titulo, valor) {
  const dt = document.createElement('dt'); dt.textContent = titulo;
  const dd = document.createElement('dd'); dd.textContent = texto(valor); lista.append(dt, dd);
}
async function abrir(id) {
  const panel = document.querySelector('#ficha'); const detalle = document.querySelector('#detalle');
  panel.hidden = false; detalle.textContent = 'Cargando ficha…';
  try {
    const ficha = await leer(`/api/v1/maquinas/${encodeURIComponent(id)}/ficha`);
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
  } catch (error) { detalle.textContent = error.message; }
}
form.addEventListener('submit', event => { event.preventDefault(); busqueda = document.querySelector('#buscar').value.trim(); pagina = 0; buscar(); });
anterior.addEventListener('click', () => { if (pagina > 0) { pagina--; buscar(); } });
siguiente.addEventListener('click', () => { pagina++; buscar(); });
buscar();
