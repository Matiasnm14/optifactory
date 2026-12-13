# Movimientos de inventario

Contrato de [#54](https://github.com/Matiasnm14/optifactory/issues/54) para registrar movimientos de la HU-12. Cada fila representa un artículo, un almacén y, si corresponde, un lote. La cantidad se expresa en la unidad del artículo y siempre es positiva.

| Tipo | Efecto físico | Referencias |
| --- | --- | --- |
| ENTRADA | Suma al saldo del almacén | Alta manual sin orden ni movimiento de origen. Las recepciones se aplican en #101. |
| SALIDA | Resta del saldo utilizable | Para producción se indica la operación de la orden. Para mantenimiento se indica la intervención. Una salida general no lleva esos vínculos. |
| DEVOLUCION | Suma al saldo del almacén de la salida | Referencia una salida previa. Artículo, almacén y lote deben coincidir. El servidor conserva el destino de la salida para trazar el consumo neto. |

La cantidad de una devolución, sumada a todas las devoluciones previas, no puede superar su salida de origen. El servidor asigna la fecha y el responsable usando la sesión. El cliente usa el mismo UUID de operación al reenviar un alta. Una vez contabilizado, el historial conserva el movimiento y su contexto.

Los almacenes carecen de asociación a áreas. Los movimientos generales se consultan con el rol de inventario y un ámbito operativo vigente. Los movimientos vinculados con producción, mantenimiento o un lote producido también respetan las áreas de esas referencias.

## Validación de salidas (#56)

El alta serializa los movimientos por artículo. Se verifica el saldo del almacén y lote, las reservas vigentes y los bloqueos de calidad. Cuando el cruce entre reservas y bloqueos sea desconocido, se autoriza solo la cantidad que estaría cubierta incluso si ambos grupos fueran disjuntos. Esa cota es para decidir una salida. El saldo exacto de la #50 sigue sin verificar en ese caso.

Una reserva sin lote reduce el saldo global del artículo en el almacén una sola vez. La salida debe caber tanto en el saldo de su lote como en el saldo global. El cálculo usa `DisponibilidadInventario`. Los movimientos y las reservas toman el mismo bloqueo de artículo. Consumir contra una reserva requiere integrar su liberación o consumo con el movimiento. Para los bloqueos solo la disposición de liberación reduce la restricción. Sus rutas de escritura siguen cerradas y deberán usar el mismo bloqueo cuando se habiliten.

Para producción, la orden debe estar en producción y el artículo debe estar en los materiales de la operación. Una intervención completada rechaza salidas nuevas. Al registrar un trabajo, el repuesto indica almacén y lote cuando corresponde. Se registra una salida vinculada al repuesto en la misma transacción. Un reenvío equivalente del trabajo conserva sus movimientos originales.

La unidad y el requisito de lote quedan fijos desde el primer movimiento. Las entradas y salidas respetan ese requisito. Una devolución conserva el lote de la salida original y permite devolver un artículo desactivado a un almacén activo.

## Contabilización e historial (#57)

Un bloqueo histórico sin almacén se considera al validar salidas del lote en cada almacén donde el lote tiene saldo físico positivo. En cada uno de esos almacenes también limita el saldo global del artículo.

El historial de movimientos es la fuente del saldo físico. Una entrada o devolución suma y una salida resta. El alta inserta una sola fila y la validación de saldo ocurre dentro de la misma transacción. Los movimientos permanecen disponibles mediante el listado y el detalle de la API. La edición y el borrado están deshabilitados.

Si el mismo usuario reenvía un movimiento equivalente con la misma clave, recibe el identificador y la fecha originales aunque el saldo haya cambiado. Si cambia el artículo, cantidad, almacén, lote, tipo o referencias, la API devuelve conflicto. PostgreSQL asegura que una clave solo se guarde una vez.

## Consulta de existencias (#51 y #52)

Una reserva activa sin lote se descuenta una vez del total del artículo en el almacén. Mientras quede cantidad por asignar, cada lote figura como `NO_VERIFICADO`, incluso si se consulta por ID. Con dos lotes de 100 y una reserva de 60, el resumen global informa 140 disponibles. Se pueden retirar hasta 100 de cualquiera de los dos lotes en la primera salida. Los mínimos por lote comparten el límite global y no se suman.

`GET /api/v1/existencias-inventario` acepta los filtros opcionales `articuloId`, `almacenId`, `loteId` y `ocultarEnCero`. La página tiene un orden fijo por código de artículo, nombre de almacén y código de lote, con los IDs como desempate. La respuesta indica si el artículo y el almacén siguen activos.

`minimoGarantizado` es la menor de dos cotas, la del lote y la del artículo en el almacén. Incluye las reservas de otras áreas porque también comprometen el stock. Si se desconoce el cruce entre reservas y bloqueos, se descuentan ambos para calcular este mínimo. El saldo exacto queda `NO_VERIFICADO` con `disponibles` y `deficit` nulos. Si los datos son inválidos, también se devuelve `minimoGarantizado` nulo.

`bloqueadas` cuenta bloqueos asignados al almacén. `bloqueoGlobalAplicable` indica cuánto del bloqueo sin almacén se considera allí y puede reflejar la misma restricción en varios almacenes. Para totales físicos se debe contar cada bloqueo global una sola vez en el registro de Calidad.

`RESERVA_SIN_LOTE_ASIGNADO` informa el disponible global del artículo en el almacén. `STOCK_HISTORICO_SIN_LOTE` identifica saldos de movimientos sin lote en artículos que ahora lo exigen. Cuando los datos impiden verificar el saldo, la fila indica `NO_VERIFICADO` y devuelve `disponibles` y `deficit` nulos.
