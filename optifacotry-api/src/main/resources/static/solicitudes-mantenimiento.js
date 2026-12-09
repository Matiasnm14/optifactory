function mostrarBandeja(id, ruta) {
  const panel = document.querySelector(id);
  const mensaje = panel.querySelector('[role=status]');
  const lista = panel.querySelector('ul');
  const anterior = panel.querySelector('[data-accion=anterior]');
  const siguiente = panel.querySelector('[data-accion=siguiente]');
  const paginaTexto = panel.querySelector('[data-pagina]');
  let pagina = 0;
  let ultimaSolicitud = 0;
  const valor = dato => dato == null || dato === '' ? 'No registrado' : String(dato);
  async function cargar() {
    const solicitud = ++ultimaSolicitud;
    mensaje.textContent = 'Consultando…'; lista.replaceChildren();
    anterior.disabled = siguiente.disabled = true;
    try {
      const params = new URLSearchParams({page: String(pagina), size: '20'});
      const respuesta = await fetch(`/api/v1/solicitudes-mantenimiento/${ruta}?${params}`);
      if (!respuesta.ok) throw new Error(respuesta.status === 403 ? 'No tienes permiso para esta bandeja.' : 'No se pudo consultar la bandeja.');
      const datos = await respuesta.json();
      if (solicitud !== ultimaSolicitud) return;
      for (const registro of datos.content || []) {
        const item = document.createElement('li');
        item.textContent = `Solicitud: ${valor(registro.id)} · Máquina: ${valor(registro.maquinaId)} · Fecha: ${valor(registro.creadaEn)} · Estado: ${valor(registro.estado)} · ${valor(registro.descripcion)}`;
        lista.append(item);
      }
      const info = datos.page;
      mensaje.textContent = info.totalElements ? `${info.totalElements} solicitud(es).` : 'No hay solicitudes para mostrar.';
      paginaTexto.textContent = ` Página ${info.number + 1} de ${Math.max(1, info.totalPages)} `;
      anterior.disabled = info.number === 0; siguiente.disabled = info.number + 1 >= info.totalPages;
    } catch (error) { if (solicitud === ultimaSolicitud) mensaje.textContent = error.message; }
  }
  anterior.addEventListener('click', () => { if (pagina > 0) { pagina--; cargar(); } });
  siguiente.addEventListener('click', () => { pagina++; cargar(); });
  cargar();
}
mostrarBandeja('#pendientes', 'pendientes');
mostrarBandeja('#mias', 'mias');
