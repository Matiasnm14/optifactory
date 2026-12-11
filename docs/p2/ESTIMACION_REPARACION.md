# Definición de la estimación de reparación

La [HU-09](https://github.com/Matiasnm14/optifactory/issues/40) permite comunicar a producción una previsión de cuándo terminará una reparación. Esta definición corresponde a la [#41](https://github.com/Matiasnm14/optifactory/issues/41); el registro y la actualización corresponden a la #42, y la consulta por producción a la #43.

## Datos de cada estimación

| Dato | Definición |
| --- | --- |
| Intervención | Identificador de la intervención a la que pertenece la previsión. |
| Finalización estimada | Fecha y hora previstas para concluir la reparación, expresadas como un instante ISO 8601 con zona u offset y almacenadas como `timestamptz`. Es una previsión, no la finalización real. |
| Autor | Identificador del usuario autenticado que registra esa versión. El servidor lo obtiene de la sesión; el cliente no puede elegirlo ni sustituirlo. No se presupone que coincida con el técnico asignado. |
| Fecha de registro | Instante en que el servidor registra esa versión; no lo suministra el cliente. |
| Motivo | Explicación de la revisión. Es obligatorio y no puede quedar vacío al cambiar una estimación existente; en el registro inicial es opcional. |

Por ejemplo, `2027-01-15T14:30:00-04:00` y `2027-01-15T18:30:00Z` representan el mismo instante. La presentación puede usar la zona del usuario y debe indicar que se trata de una fecha prevista. La fecha objetivo de asignación de la intervención es un dato distinto y no se actualiza automáticamente con esta estimación.

## Reglas funcionales para las siguientes tareas

- Una estimación está asociada a una intervención existente. El acceso debe respetar los roles autorizados y todas las áreas relacionadas con esa intervención, incluida la máquina, la solicitud, la parada, la orden y el técnico cuando correspondan. `MANTENIMIENTO` y `RESPONSABLE_MANTENIMIENTO` pueden registrar estimaciones dentro de su alcance.
- La primera versión requiere intervención y fecha de finalización estimada. Cada modificación posterior requiere una nueva fecha y un motivo no vacío; conserva la versión anterior junto con su autor y fecha de registro. El autor y la fecha se generan en el servidor para cada versión.
- La previsión vigente es la última versión registrada para la intervención. Si varias versiones comparten fecha de registro, la implementación deberá usar un orden de revisión estable para determinar cuál es la última; no debe depender de un UUID aleatorio ni de una fecha inventada.
- Si todavía no hay una estimación, producción debe ver que no existe una previsión, sin confundir esa ausencia con una fecha real. La consulta por producción y sus permisos se implementan en la #43.
- Una fecha prevista ya vencida sigue siendo una previsión y no demuestra que la reparación haya terminado. Esta definición no impone que sea futura ni calcula una duración sin un instante inicial acordado.
- Registrar o actualizar la estimación no cambia el estado de la intervención ni autoriza el retorno al servicio. La finalización y su historial corresponden a la HU-08; el retorno se trata en las issues #64, #65, #66 y #67.

## Alcance y estado actual

La #42 implementa `POST /api/v1/estimaciones-reparacion` con `intervencionId`, `finalizacionEstimada` y un `motivo` opcional. La primera estimación solo puede registrarse una vez por intervención. `PUT /api/v1/estimaciones-reparacion/{id}` recibe una fecha distinta y un motivo no vacío; el identificador debe ser el de la versión vigente y la respuesta identifica la nueva versión. Para consultar el historial, mantenimiento puede filtrar `GET /api/v1/estimaciones-reparacion?intervencionId=...`; por defecto se presenta la revisión más reciente primero. Cada registro conserva su autor y fecha del servidor; los campos desconocidos se rechazan y no hay borrado por API. Los accesos de lectura y escritura respetan todas las áreas de la intervención.

La migración V20 conserva los registros históricos, asigna números de revisión y exige los datos obligatorios en escrituras nuevas. Ordena las versiones antiguas por fecha de registro y usa un desempate técnico cuando esta falta o coincide: ese desempate no reconstruye una cronología histórica desconocida. El historial legado incompleto requiere revisión antes de considerarlo fiable. La #43 presenta la revisión vigente en el monitoreo de producción: `SUPERVISION_PRODUCCION` consulta intervenciones dentro de todas sus áreas autorizadas mediante `GET /api/v1/intervenciones/previsiones-reparacion`. Se muestra como fecha prevista; cuando no existe, se indica «Sin estimación». Si la última versión histórica no tiene fecha, se señala como incompleta. La consulta es paginada y no expone los motivos ni el historial de mantenimiento.
