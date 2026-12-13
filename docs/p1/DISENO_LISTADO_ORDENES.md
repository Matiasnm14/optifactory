# Listado de órdenes de producción

El supervisor usa el listado para reconocer cada orden, revisar su situación y abrir el detalle. La [#192](https://github.com/Matiasnm14/optifactory/issues/192) define la vista de la [HU-29](https://github.com/Matiasnm14/optifactory/issues/191).

## Vista

| Orden | Producto | Cantidad objetivo | Estado | Prioridad | Línea | Fecha objetivo |
| --- | --- | ---: | --- | --- | --- | --- |
| `OP-000123` | Botella de 500 ml | 1000 | Programada | Alta | Línea 2 | 18/12/2026 |
| `OP-000124` | Tapa rosca | 2000 | Borrador | Sin prioridad | Sin asignar | Sin fecha |

El código visible funciona como enlace al detalle cuando se implemente la #195. La navegación usa el UUID de la orden. En pantallas estrechas, la tabla admite desplazamiento horizontal y conserva encabezados para cada columna. Los estados siempre tienen una etiqueta de texto.

La paginación usa los metadatos de la API y se mantiene visible cuando hay resultados. Durante la carga se indica que la consulta está en curso. Una página sin órdenes autorizadas muestra «No hay órdenes para mostrar». Un error de consulta muestra un mensaje y permite reintentar. Cuando se añadan búsqueda y filtros, una consulta válida sin coincidencias ofrece modificar o limpiar los criterios.

## Datos para implementar la vista

| Columna | Dato y presentación |
| --- | --- |
| Orden | Mostrar `codigo`. Conservar `id` al navegar. Usar el UUID como respaldo para una orden histórica sin código. |
| Producto | `versionId` identifica la versión que pertenece al producto. Mostrar el nombre del producto asociado a esa versión. |
| Cantidad objetivo | Mostrar `cantidadObjetivo` con el formato numérico local. Si falta, mostrar «Sin cantidad». |
| Estado | Mostrar la etiqueta legible de `estado`. |
| Prioridad | Mostrar la etiqueta legible de `prioridad` o «Sin prioridad». |
| Línea | `lineaId` identifica la línea. Mostrar su nombre o «Sin asignar» si la orden carece de línea. |
| Fecha objetivo | Formatear `fechaObjetivo` como fecha de calendario sin conversión de huso horario. Si falta, mostrar «Sin fecha». |

`GET /api/v1/ordenes-produccion` ya devuelve una página de órdenes acotada a las áreas del usuario. La respuesta actual trae los identificadores de la versión y la línea, por lo que la vista necesita resolver ambos nombres. Se propone obtenerlos en la misma consulta paginada mediante una proyección del servidor que conserve el alcance por área y evite peticiones adicionales por fila. El enriquecimiento de la respuesta se implementará después de validar el diseño.

## Continuación

- [#193](https://github.com/Matiasnm14/optifactory/issues/193) incorpora la búsqueda por identificador.
- [#194](https://github.com/Matiasnm14/optifactory/issues/194) incorpora los filtros combinables y la acción para limpiarlos.
- [#195](https://github.com/Matiasnm14/optifactory/issues/195) incorpora la navegación al detalle y verifica que listado y detalle respeten el alcance por área.
