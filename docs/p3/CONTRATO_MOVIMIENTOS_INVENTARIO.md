# Movimientos de inventario

Contrato de [#54](https://github.com/Matiasnm14/optifactory/issues/54) para registrar movimientos de la HU-12. Cada fila representa un artículo, un almacén y, si corresponde, un lote. La cantidad se expresa en la unidad del artículo y siempre es positiva.

| Tipo | Efecto físico | Referencias |
| --- | --- | --- |
| ENTRADA | Suma al saldo del almacén | Alta manual sin orden ni movimiento de origen. Las recepciones se aplican en #101. |
| SALIDA | Resta del saldo utilizable | Para producción se indica la operación de la orden. Para mantenimiento se indica la intervención. Una salida general no lleva esos vínculos. |
| DEVOLUCION | Suma al saldo del almacén de la salida | Referencia una salida previa. Artículo, almacén y lote deben coincidir. El servidor conserva el destino de la salida para trazar el consumo neto. |

La cantidad de una devolución, sumada a todas las devoluciones previas, no puede superar su salida de origen. El servidor asigna la fecha y el responsable usando la sesión. El cliente usa el mismo UUID de operación al reenviar un alta. Una vez contabilizado, el historial conserva el movimiento y su contexto.

Los almacenes carecen de asociación a áreas. Los movimientos generales se consultan con el rol de inventario y un ámbito operativo vigente. Los movimientos vinculados con producción, mantenimiento o un lote producido también respetan las áreas de esas referencias.
