import { useCallback, useState } from 'react';
import { useRequest } from './api.js';
import { loadOrderResourcePage } from './order-detail.js';
import { Notice, Panel, Query, Table } from './ui.jsx';

export function OrderPagedTable({ orderId, resource, title, empty, headers, row, rowKey = item => item.id }) {
  const [page, setPage] = useState(0);
  const load = useCallback(signal => loadOrderResourcePage(orderId, resource, page, signal), [orderId, resource, page]);
  const request = useRequest(load);
  return <Panel title={title}>
    {request.error?.status === 404 ? <Notice error={request.error} /> :
      <Query request={request} forbiddenMessage="Sin acceso a esta sección.">{data => <>
        <Table caption={title} headers={headers} rows={data.content} empty={empty}
          row={item => <tr key={rowKey(item)}>{row(item)}</tr>} />
        {(data.page.totalPages > 1 || page > 0) && <nav className="order-resource-pagination" aria-label={`Páginas de ${title.toLowerCase()}`}>
          <button type="button" disabled={request.pending || page === 0} onClick={() => setPage(page - 1)}>Anterior</button>
          <span aria-live="polite">Página {page + 1} de {data.page.totalPages || 1}</span>
          <button type="button" disabled={request.pending || page + 1 >= data.page.totalPages}
            onClick={() => setPage(page + 1)}>Siguiente</button>
        </nav>}
      </>}</Query>}
    {request.error && ![401, 403, 404].includes(request.error.status) && page > 0 &&
      <button type="button" onClick={() => setPage(page - 1)}>Volver a la página anterior</button>}
  </Panel>;
}
