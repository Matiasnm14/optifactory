import { useState } from 'react';
import { orderCreationOptions, saveNewOrder } from './order-create.js';
import { FormDialog, Select } from './ui.jsx';

export function NewOrder({ data, close, saved }) {
  const [versionId, setVersionId] = useState('');
  const { versions, areas, catalogAvailable } = orderCreationOptions(data);
  const unit = versions.find(version => version.id === versionId)?.unit;
  const canSubmit = catalogAvailable && versions.length > 0 && areas.length > 0;
  return <FormDialog title="Nueva orden de producción" close={close} onSave={saveNewOrder} onSaved={saved}
    submitLabel="Crear orden" submitDisabled={!canSubmit}>
    <Select name="version" label="Versión del producto" options={versions.map(version => [version.id, version.label])}
      value={versionId} onChange={event => setVersionId(event.target.value)} required />
    <Select name="area" label="Área de producción" options={areas} required />
    <label>
      {unit ? `Cantidad objetivo (${unit})` : 'Cantidad objetivo'}
      <input name="quantity" type="text" inputMode="decimal" required />
    </label>
    <label>Fecha objetivo<input name="date" type="date" required /></label>
    {!catalogAvailable ? <p className="muted">El catálogo de productos, versiones o áreas no está disponible.</p>
      : !canSubmit && <p className="muted">Para crear una orden necesitas un área activa y una versión de un producto activo.</p>}
  </FormDialog>;
}
