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

Un bloqueo histórico sin almacén se considera al validar salidas del lote en cualquier almacén. Para calcular el límite global de un almacén también se incluye una sola vez.

El historial de movimientos es la fuente del saldo físico. Una entrada o devolución suma y una salida resta. El alta inserta una sola fila y la validación de saldo ocurre dentro de la misma transacción. Los movimientos permanecen disponibles mediante el listado y el detalle de la API. La edición y el borrado están deshabilitados.

Si el mismo usuario reenvía un movimiento equivalente con la misma clave, recibe el identificador y la fecha originales aunque el saldo haya cambiado. Si cambia el artículo, cantidad, almacén, lote, tipo o referencias, la API devuelve conflicto. PostgreSQL asegura que una clave solo se guarde una vez.
