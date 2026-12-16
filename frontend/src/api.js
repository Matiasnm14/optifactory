import { useCallback, useEffect, useState } from 'react';

export async function api(path, options = {}, parse) {
  let response;
  try {
    response = await fetch(path, {
      credentials: 'same-origin', cache: 'no-store', ...options,
      headers: { Accept: 'application/json', ...options.headers },
    });
  } catch (error) {
    if (error.name === 'AbortError') throw error;
    throw new Error('No se pudo conectar con Optifactory.');
  }
  if (response.status === 401 || response.redirected) {
    if (location.pathname !== '/login') location.replace('/login?expired');
    throw Object.assign(new Error('Tu sesión terminó. Vuelve a ingresar.'), { status: 401 });
  }
  if (!response.ok) {
    const body = await response.json().catch(() => ({}));
    const message = {
      403: 'Tu cuenta no tiene acceso a esta información u operación.',
      404: 'El registro no está disponible en tus áreas.',
    }[response.status];
    throw Object.assign(new Error(message || body.detail || 'No se pudo completar la solicitud.'), {
      status: response.status, codigo: body.codigo, lineaId: body.lineaId,
    });
  }
  if (response.status === 204) return null;
  return parse ? parse(await response.text()) : response.json();
}

export async function collection(resource, signal, filters = {}, parse) {
  const rows = [];
  let page = 0;
  let result;
  do {
    const params = new URLSearchParams({ ...filters, page, size: 100 });
    result = await api(`/api/v1/${resource}?${params}`, { signal }, parse);
    rows.push(...result.content);
    page++;
  } while (page < result.page.totalPages);
  return rows;
}

export async function resources(required, optional, signal, parsers = {}) {
  const entries = await Promise.all([...required, ...optional].map(async key => {
    try {
      return [key, await collection(key, signal, {}, parsers[key])];
    } catch (error) {
      if (error.status === 403 && optional.includes(key)) return [key, null];
      throw error;
    }
  }));
  return Object.fromEntries(entries);
}

export async function write(resource, body, method, headers = {}, encode = JSON.stringify) {
  const csrf = await api('/api/v1/csrf');
  return api(`/api/v1/${resource}`, {
    method,
    headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token, ...headers },
    body: encode(body),
  });
}

export const post = (resource, body, headers) => write(resource, body, 'POST', headers);
export const put = (resource, body) => write(resource, body, 'PUT');

export async function withOrderProgress(data, signal, include) {
  const orders = (data['ordenes-produccion'] ?? []).filter(include);
  const progress = new Map();
  for (let offset = 0; offset < orders.length; offset += 6) {
    await Promise.all(orders.slice(offset, offset + 6).map(async order => {
      try {
        const value = await api(`/api/v1/ordenes-produccion/${order.id}/avance`, { signal });
        progress.set(order.id, value);
      } catch (error) {
        if (error.status !== 403 && error.status !== 404) throw error;
      }
    }));
  }
  return { ...data, orderProgress: progress };
}

export function useRequest(load) {
  const [sequence, setSequence] = useState(0);
  const [result, setResult] = useState({ data: null, error: null, pending: true });
  const refresh = useCallback(() => setSequence(n => n + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    setResult(previous => ({ data: previous.load === load ? previous.data : null, load, error: null, pending: true }));
    load(controller.signal).then(data => {
      if (!controller.signal.aborted) setResult({ data, load, error: null, pending: false });
    }).catch(error => {
      if (!controller.signal.aborted) setResult({ data: null, load, error, pending: false });
    });
    return () => controller.abort();
  }, [load, sequence]);

  return { ...result, data: result.load === load ? result.data : null, refresh };
}
