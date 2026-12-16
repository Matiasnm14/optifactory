// La clave y los datos se conservan cuando no se conoce el resultado del envío.
export async function saveMaintenanceWork({ storage, storageKey, body, send, newKey }) {
  const signature = JSON.stringify(body);
  const current = JSON.parse(storage.getItem(storageKey) || 'null');
  if (current && signature !== current.signature) throw new Error('Hay un envío pendiente. Reintentá con los mismos datos.');
  const attempt = current ?? { signature, body, key: newKey() };
  storage.setItem(storageKey, JSON.stringify(attempt));
  try {
    const result = await send({ ...body, claveOperacion: attempt.key });
    storage.removeItem(storageKey);
    return result;
  } catch (error) {
    if (!current && error.status >= 400 && error.status < 500 && error.status !== 401) storage.removeItem(storageKey);
    throw error;
  }
}
