const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

async function registrar(form, endpoint, preparar) {
  const output = form.querySelector('output');
  const boton = form.querySelector('button');
  output.textContent = '';
  try {
    const datos = preparar(new FormData(form));
    boton.disabled = true;
    const csrfResponse = await fetch('/api/v1/csrf', { headers: { Accept: 'application/json' } });
    if (!csrfResponse.ok) throw new Error('No se pudo iniciar la solicitud. Comprueba tu sesión.');
    const csrf = await csrfResponse.json();
    const respuesta = await fetch(endpoint, {
      method: 'POST',
      headers: {
        Accept: 'application/json, application/problem+json',
        'Content-Type': 'application/json',
        [csrf.headerName]: csrf.token
      },
      body: JSON.stringify(datos)
    });
    const resultado = await respuesta.json();
    if (!respuesta.ok) throw new Error(resultado.detail || 'No se pudo guardar el registro.');
    form.reset();
    output.textContent = `Registro creado. Identificador: ${resultado.id}`;
  } catch (error) {
    output.textContent = error.message || 'No se pudo completar la solicitud.';
  } finally {
    boton.disabled = false;
  }
}

function uuid(valor, etiqueta, obligatorio = false) {
  const limpio = valor.trim();
  if (!limpio && !obligatorio) return null;
  if (!uuidPattern.test(limpio)) throw new Error(`Introduce un identificador válido para ${etiqueta}.`);
  return limpio;
}

function capacidad(datos) {
  const cantidad = datos.get('capacidadCantidad').trim();
  const unidad = datos.get('capacidadUnidad').trim();
  const periodo = datos.get('capacidadPeriodoSegundos').trim();
  if ((cantidad || unidad || periodo) && !(cantidad && unidad && periodo)) {
    throw new Error('Completa la cantidad, la unidad y el período de capacidad.');
  }
  if (cantidad && Number(cantidad) <= 0) {
    throw new Error('La capacidad debe ser mayor que cero.');
  }
  return { cantidad: cantidad || null, unidad: unidad || null, periodo: periodo ? Number(periodo) : null };
}

document.querySelector('#linea').addEventListener('submit', event => {
  event.preventDefault();
  registrar(event.currentTarget, '/api/v1/lineas', datos => {
    const nombre = datos.get('nombre').trim();
    if (!nombre) throw new Error('Indica el nombre de la línea.');
    const { cantidad, unidad, periodo } = capacidad(datos);
    const dotacion = datos.get('dotacionMinima');
    return {
      nombre,
      areaId: uuid(datos.get('areaId'), 'el área', true),
      ubicacion: datos.get('ubicacion').trim() || null,
      capacidad: cantidad,
      unidadCapacidad: unidad,
      periodoCapacidad: periodo === null ? null : `${periodo} seconds`,
      dotacionMinima: dotacion ? Number(dotacion) : null,
      activo: datos.has('activo')
    };
  });
});

document.querySelector('#maquina').addEventListener('submit', event => {
  event.preventDefault();
  registrar(event.currentTarget, '/api/v1/maquinas', datos => {
    const codigo = datos.get('codigo').trim();
    const nombre = datos.get('nombre').trim();
    if (!codigo || !nombre) throw new Error('Indica el código y el nombre de la máquina.');
    return {
      codigo,
      nombre,
      lineaId: uuid(datos.get('lineaId'), 'la línea'),
      ubicacion: datos.get('ubicacion').trim() || null,
      activo: datos.has('activo')
    };
  });
});

document.querySelector('#compatibilidad').addEventListener('submit', event => {
  event.preventDefault();
  registrar(event.currentTarget, '/api/v1/recursos-compatibles', datos => {
    const maquinaId = uuid(datos.get('maquinaId'), 'la máquina');
    const lineaId = uuid(datos.get('lineaId'), 'la línea');
    if (!maquinaId && !lineaId) throw new Error('Indica una máquina o una línea.');
    const { cantidad, unidad, periodo } = capacidad(datos);
    return {
      operacionId: uuid(datos.get('operacionId'), 'la operación', true),
      maquinaId,
      lineaId,
      capacidadCantidad: cantidad,
      capacidadUnidad: unidad,
      capacidadPeriodoSegundos: periodo
    };
  });
});
