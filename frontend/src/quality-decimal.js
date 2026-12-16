import { compareNumber, isLosslessNumber, LosslessNumber, parse, stringify } from 'lossless-json';
import { write } from './api.js';

// Los límites y las mediciones deben viajar como números JSON, no como cadenas.
export function decimal(raw) {
  const value = raw?.trim().replace(',', '.');
  const parts = /^([+-]?)(\d*)(?:\.(\d*))?(?:[eE]([+-]?\d+))?$/.exec(value);
  if (!parts || !(parts[2] || parts[3]) || Math.abs(Number(parts[4] ?? 0)) > 16383) {
    throw new Error('Indica una medida numérica válida.');
  }
  const integer = parts[2].replace(/^0+/, '') || '0';
  const fraction = parts[3] ? '.' + parts[3] : '';
  const exponent = parts[4] ? 'e' + parts[4] : '';
  return new LosslessNumber((parts[1] === '-' ? '-' : '') + integer + fraction + exponent);
}

export function inverted({ minimo, maximo }) {
  return minimo != null && maximo != null && compareNumber(String(minimo), String(maximo)) > 0;
}

export function parseQuality(text) {
  return parse(text, (key, value) => isLosslessNumber(value) && !['minimo', 'maximo', 'valor'].includes(key)
    ? Number(value.toString()) : value);
}

export function saveQuality(resource, id, body) {
  return write(id ? resource + '/' + id : resource, body, id ? 'PUT' : 'POST', {}, stringify);
}
