# Listado de órdenes de producción

El supervisor usa el listado para reconocer cada orden, revisar su situación y abrir el detalle. La [#192](https://github.com/Matiasnm14/optifactory/issues/192) define la vista de la [HU-29](https://github.com/Matiasnm14/optifactory/issues/191).

## Vista

| Orden | Producto | Cantidad objetivo | Estado | Prioridad | Línea | Fecha objetivo |
| --- | --- | ---: | --- | --- | --- | --- |
| `OP-000123` | Botella de 500 ml | 1000 | Programada | Alta | Línea 2 | 18/12/2026 |
| `OP-000124` | Tapa rosca | 2000 | Borrador | Sin prioridad | Sin asignar | Sin fecha |

El código visible funciona como enlace al detalle y la navegación usa el UUID de la orden. En pantallas estrechas, la tabla admite desplazamiento horizontal y conserva encabezados para cada columna. Los estados siempre tienen una etiqueta de texto.

La paginación usa los metadatos de la API. Durante la carga se indica que la consulta está en curso. Un listado vacío muestra «No hay órdenes para mostrar». Una búsqueda válida sin coincidencias ofrece modificar o limpiar los criterios. Ante un fallo de conexión o del servidor, se puede reintentar la última página solicitada.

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

`GET /api/v1/ordenes-produccion` devuelve una página de órdenes acotada a las áreas del usuario. Cada fila incluye `productoNombre` y `lineaNombre` junto con los identificadores existentes. La consulta paginada carga el catálogo y la línea en el servidor. La vista provisional está disponible en `/ordenes-produccion/`.

## Búsqueda y filtros

- `identificador` da prioridad al UUID de una orden visible. Si el UUID queda fuera de las áreas del usuario o no existe, se busca el texto como código en esas mismas áreas, incluidos los códigos históricos con formato UUID. Para códigos, se prioriza la coincidencia literal. Si solo coincide al ignorar mayúsculas, debe haber una única orden visible. Si hay varias, se devuelve `409` y se solicita el código exacto o el UUID. La página queda vacía cuando no hay coincidencias visibles. [#193](https://github.com/Matiasnm14/optifactory/issues/193)
- `estado`, `productoId` y `lineaId` filtran por coincidencia exacta. `prioridad` admite el texto mostrado en la lista y el valor guardado. El producto abarca todas sus versiones. El rango `fechaObjetivoDesde` y `fechaObjetivoHasta` usa fechas `AAAA-MM-DD` con límites inclusivos y admite cualquiera de los dos límites por separado. Todos los filtros se combinan con `AND`. [#194](https://github.com/Matiasnm14/optifactory/issues/194)
- La vista ordena por código con desempate por UUID. Buscar o limpiar vuelve a la primera página. Cambiar de página conserva la consulta aplicada. Si se abre un enlace a una página que ya no existe, la vista carga la última disponible y actualiza la URL.

## Acceso al detalle

La vista `/ordenes-produccion/{id}` muestra los datos básicos de una orden con `GET /api/v1/ordenes-produccion/{id}`. El endpoint exige `OPERACION` o `SUPERVISION_PRODUCCION` y verifica el área antes de devolver los datos. Una orden inexistente o fuera del alcance del usuario recibe el mismo `404`. [#195](https://github.com/Matiasnm14/optifactory/issues/195)

El enlace **Volver al listado** recupera los filtros aplicados y la página mediante parámetros del enlace. El historial, los recursos, las incidencias y los resultados acumulados corresponden a la [HU-30](https://github.com/Matiasnm14/optifactory/issues/196).
