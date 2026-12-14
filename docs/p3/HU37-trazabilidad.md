# HU-37 · Trazabilidad de un lote

## Materiales y operaciones (#107)

Una salida de inventario vinculada con una operación acredita el consumo para su orden. Se resta cada devolución por su movimiento de origen. Se omiten las salidas totalmente devueltas y los movimientos generales o de mantenimiento. Una cantidad neta desconocida se informa como nula y no acredita productos afectados. Las reservas y la lista de materiales previstos no acreditan consumo.

El vínculo con los productos reutiliza la operación de origen y los pasos de las porciones de #108. Una operación repetida en varias porciones se considera una sola vez por lote. Cuando una operación interviene en varios lotes, la cantidad pertenece a la salida de la operación. No hay un reparto acreditado entre los productos. Compartir orden sin una operación vinculada no demuestra que se haya usado el material en todos los lotes de la orden.

## Inspecciones e incidencias (#109)

Las inspecciones indican si se registraron para el lote o para su orden de origen. Las referencias directas al lote se conservan aunque la inspección o la alerta corresponda a una orden consumidora visible. Una referencia explícita a otro lote se excluye aunque coincida la orden. Se muestran los bloqueos como antecedentes, incluso si ya se levantaron. Las alertas conservan los filtros de destinatario y área. Se incluyen solo paradas con orden_id igual a la orden de origen y permiso de lectura de paradas. Una parada de la línea sin orden explícita queda fuera aunque coincida en el tiempo. No se expone el contenido interno de las alertas.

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

## Línea de fabricación

La consulta busca el registro de producción de la porción raíz del lote, dentro de su orden y operación. Si su línea es visible en el área de origen, devuelve su identificador y nombre con `origen.fuenteLinea = REGISTRO_PRODUCCION`. Una reprogramación posterior de la orden no sustituye ese dato.

Sin una línea acreditada, se informa el faltante. Si la orden tiene línea visible, se muestra como `ASIGNACION_ACTUAL`. Si tampoco la tiene, los tres campos de línea son nulos. Las máquinas con vínculo LINEA_ACTUAL pertenecen a la asignación actual de la orden.

## Visibilidad y registros incompletos

- Cuando hay consumos netos o sin verificar que el usuario no puede consultar, faltantes informa cuántos se omitieron. Distingue los materiales sin área de los ajenos al ámbito del usuario. Las devoluciones totales se descuentan antes de contar. Los productos ocultos se cuentan una vez por lote y no se exponen sus identificadores.
- Si el lote solicitado carece de un área autorizada, se mantiene el 404. Si la operación de un lote ya autorizado no permite recuperar una orden visible, origen queda en null y se informa el motivo.
- El envío vincula a la máquina aunque haya cambiado de línea. Si actualmente no tiene línea o pertenece a otra área, solo se conserva el identificador histórico de la máquina. El nombre y el código actuales quedan ocultos.
- Para cada bloqueo, cantidadVigente procede de saldos_bloqueo_lote. El estado es VIGENTE si queda material restringido, LEVANTADO si el saldo es cero o NO_VERIFICADO si el saldo es desconocido. Una autorización de descarte pendiente de ejecución no equivale a una salida física.

## Selector y consultas

El selector usa GET /api/v1/lotes/selector?texto=ABC&page=0&size=25. Busca fragmentos de código sin distinguir mayúsculas, limita la página a 100 opciones y ordena por código e identificador. El indicador duplicado compara los códigos visibles antes de paginar y recorta los mismos espacios iniciales y finales que la interfaz. Conserva los espacios interiores y distingue mayúsculas de minúsculas al comparar etiquetas. El selector añade el identificador si hay códigos duplicados. Si el código está vacío o no tiene caracteres visibles, el selector, el título y los enlaces muestran únicamente el identificador del lote. El panel de controles directos se limita a resultados registrados para el lote. La trazabilidad incluye además las inspecciones de la orden.

La consulta por lote filtra los enlaces antes de unir el origen y los pasos de las porciones. La consulta inversa filtra por las operaciones de consumo. V37 ya indexa lotes.operacion_origen_id. V48 indexa todas las porciones por lote, incluidas las hijas que quedan fuera del índice parcial de V17.
