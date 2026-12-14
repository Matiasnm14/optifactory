# HU-14 · Solicitudes de reposición

Inventario puede solicitar material por faltantes o nivel bajo. La solicitud es un registro de seguimiento. Aprobarla no modifica existencias, compras ni reservas.

| Operación | Datos |
| --- | --- |
| POST /api/v1/solicitudes-reposicion | articuloId activo, cantidad positiva en la unidad del artículo y motivo visible. ordenId opcional. Sin orden se usa areaId o la única área asignada. |
| GET /api/v1/solicitudes-reposicion | Página de solicitudes del ámbito autorizado. El sufijo /{id} consulta una en detalle. |
| POST /api/v1/solicitudes-reposicion/{id}/decision | decision APROBAR o RECHAZAR. justificacion obligatoria para rechazar. |

El servidor asigna id, solicitanteId, creadaEn y estado PENDIENTE. La única decisión registra decididoPor y decididoEn y deja el estado APROBADA o RECHAZADA. Una segunda decisión devuelve 409. Todas las operaciones requieren INVENTARIO y acceso al área, que proviene de la orden cuando existe. El artículo debe figurar en las operaciones de la orden o en su versión de producto.

V46 conserva los registros previos sin reconstruir datos desconocidos. Las filas antiguas sin orden ni área quedan fuera de las consultas hasta su conciliación. Las restricciones se aplican a las escrituras nuevas.

## Solicitudes históricas pendientes

En el listado y el detalle, una solicitud pendiente con datos incompletos se presenta como **PENDIENTE_CONCILIACION**. El campo mensajeConciliacion indica qué datos se deben completar o revisar. Por ejemplo, si faltan el solicitante y la fecha de creación, Inventario muestra ambos campos en lugar de ofrecer Resolver. Aprobar o rechazar devuelve 409 con la misma explicación.

Este estado se calcula al consultar la solicitud. El registro original se conserva. Al conciliar los datos con evidencia, una pendiente válida vuelve a admitir una decisión.

Si PostgreSQL conserva una cantidad histórica NaN, Infinity o -Infinity, el listado y el detalle devuelven cantidad en null y cantidadNoFinita con el texto original. La solicitud pendiente requiere conciliación y no admite decisiones. Las cantidades finitas mantienen su valor numérico y cantidadNoFinita queda en null.
