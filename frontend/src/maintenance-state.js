export function updateSparePart(rows, index, key, value) {
  return rows.map((row, i) => i === index
    ? { ...row, [key]: value, ...(key === 'articuloId' && row.articuloId !== value ? { loteId: '' } : {}) } : row);
}

export function pageForResource(position, resource) {
  return position.resource === resource ? position.page : 0;
}

export function changedEstimate(date, previousInput) {
  return !previousInput || date !== previousInput;
}
