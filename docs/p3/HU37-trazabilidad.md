# HU-37 · Trazabilidad de un lote

## Materiales y operaciones (#107)

Una salida de inventario vinculada con una operación acredita el consumo para su orden. Se resta cada devolución por su movimiento de origen. Se omiten las salidas totalmente devueltas y los movimientos generales o de mantenimiento. Una cantidad neta desconocida se informa como nula y no acredita productos afectados. Las reservas y la lista de materiales previstos no acreditan consumo.

El vínculo con los productos reutiliza la operación de origen y los pasos de las porciones de #108. Una operación repetida en varias porciones se considera una sola vez por lote. Cuando una operación interviene en varios lotes, la cantidad pertenece a la salida de la operación. No hay un reparto acreditado entre los productos. Compartir orden sin una operación vinculada no demuestra que se haya usado el material en todos los lotes de la orden.

## Inspecciones e incidencias (#109)

Las inspecciones indican si se registraron para el lote o para su orden de origen. No se heredan las de otro lote producidas en la misma orden. Se muestran los bloqueos como antecedentes, incluso si ya se levantaron. Las alertas conservan los filtros de destinatario y área. Las paradas de la orden solo aparecen con permiso de consulta de paradas. No se expone el contenido interno de las alertas.
