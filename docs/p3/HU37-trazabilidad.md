# HU-37 · Trazabilidad de un lote

## Materiales y operaciones (#107)

Una salida de inventario vinculada con una operación acredita el consumo para su orden. Se resta cada devolución por su movimiento de origen. Se omiten las salidas totalmente devueltas y los movimientos generales o de mantenimiento. Una cantidad neta desconocida se informa como nula y no acredita productos afectados. Las reservas y la lista de materiales previstos no acreditan consumo.

El vínculo con los productos reutiliza la operación de origen y los pasos de las porciones de #108. Una operación repetida en varias porciones se considera una sola vez por lote. Cuando una operación interviene en varios lotes, la cantidad pertenece a la salida de la operación. No hay un reparto acreditado entre los productos. Compartir orden sin una operación vinculada no demuestra que se haya usado el material en todos los lotes de la orden.

## Inspecciones e incidencias (#109)

Las inspecciones indican si se registraron para el lote o para su orden de origen. No se heredan las de otro lote producidas en la misma orden. Se muestran los bloqueos como antecedentes, incluso si ya se levantaron. Las alertas conservan los filtros de destinatario y área. Las paradas de la orden solo aparecen con permiso de consulta de paradas. No se expone el contenido interno de las alertas.

## Consulta en ambos sentidos (#110)

En **Personal y calidad**, elige un lote en **Trazabilidad de lotes** o ábrelo desde el buscador. Los enlaces permiten pasar de un producto a sus materiales y de cada material a sus productos relacionados. Cada consulta muestra un nivel. Se puede seguir navegando si un producto fue insumo de otro proceso.

`GET /api/v1/lotes/{id}/trazabilidad` requiere CALIDAD. Una cuenta sin ese rol recibe 403. Si el lote no existe o está fuera de sus áreas, recibe 404. El servicio verifica el ámbito del lote de material y de la orden consumidora. La respuesta se obtiene en una sola transacción de lectura con aislamiento repetible.

| Campo | Interpretación |
| --- | --- |
| lote, origen | Lote consultado y, si se produjo, su orden, operación y línea. |
| maquinas | ENVIO_ORDEN identifica el destino de un envío. LINEA_ACTUAL indica pertenencia actual a la línea. Ninguno prueba por sí solo la ejecución histórica. |
| materiales | Salidas de materiales de las operaciones vinculadas al producto. Una salida sin lote conserva el artículo y la operación. |
| usos | Salidas del lote consultado a operaciones de producción, incluso cuando aún no se identifica el producto. |
| productosAfectados | Un registro por lote producido, con las operaciones que documentan el vínculo. |
| calidad | Inspecciones e incidencias con alcance LOTE u ORDEN. |
| faltantes | Advertencias sobre vínculos ausentes o cantidades que no se pudieron verificar. |

Para verificar el recorrido, registrar una salida de 8 unidades hacia una operación y devolver 3. El producto asociado debe mostrar 5 unidades en materiales. El lote de material debe mostrar esa misma salida y el producto relacionado. Al devolver las 5 restantes desaparece el vínculo de consumo neto. El historial de movimientos se conserva.
