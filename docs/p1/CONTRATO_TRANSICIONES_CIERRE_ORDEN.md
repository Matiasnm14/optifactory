# Reglas para finalizar, cerrar y cancelar una orden

La HU-35 distingue el fin de la producción, el cierre después de revisar los resultados y la cancelación. Las tres acciones requieren un usuario con el rol `SUPERVISION_PRODUCCION` y acceso al área de la orden. La #129 define las reglas que usarán las acciones de la API y el registro de avance. [Tarea #129](https://github.com/Matiasnm14/optifactory/issues/129) · [Criterios de HU-35](https://github.com/Matiasnm14/optifactory/issues/126#issuecomment-6920231624)

## Matriz de transiciones

| Acción | Origen | Destino | Condiciones |
| --- | --- | --- | --- |
| Finalizar | `EN_PRODUCCION` | `FINALIZADA` | El supervisor confirma que terminó la producción. Se registran el responsable y la fecha de finalización. |
| Finalizar | `PAUSADA` | `FINALIZADA` | El supervisor confirma que la producción termina desde la pausa y deja una justificación. Se registran el responsable, la fecha, el estado de origen y el motivo. |
| Cerrar | `FINALIZADA` | `CERRADA` | El supervisor revisa las cantidades finales y los controles definidos. Las unidades pendientes de revisión deben quedar resueltas. Se revisan e identifican las reservas pendientes y se justifica toda diferencia entre las unidades aceptadas y el objetivo. |
| Cancelar | `BORRADOR`, `PROGRAMADA`, `EN_PRODUCCION` o `PAUSADA` | `CANCELADA` | Se requiere un motivo y se identifican las reservas pendientes de revisión o liberación. Se conserva el historial de avances. |

`CERRADA` y `CANCELADA` son estados terminales para estas acciones. Si se solicita una transición fuera de la matriz o se repite una acción ya aplicada, el resultado es un conflicto de estado y se conserva el historial original. Cuando se implementen las acciones, la API comprobará el estado vigente y guardará el cambio y su evento dentro de la misma transacción. El servidor obtendrá el responsable y la fecha. [Modelo de eventos de orden](../../data/src/main/java/edu/upb/optifacotry/repository/entity/EventoOrden.java)

La finalización desde pausa queda registrada como decisión del supervisor y su motivo se muestra en la revisión de cierre. Si un responsable autorizado objeta la justificación durante esa revisión, deja constancia de la observación y la orden queda `FINALIZADA` mientras se resuelve. El evento original se conserva. Una aprobación independiente o una reapertura requieren definir la jerarquía y un flujo explícito.

## Cantidades y registros de avance

- El detalle de la orden muestra el objetivo, el total procesado y su desglose en aceptadas, rechazadas y pendientes de revisión. El avance contra el objetivo usa las aceptadas. Todas las cantidades se expresan en la unidad del producto. Un dato final ausente requiere revisión antes del cierre. [Contrato de cantidades de la #18](CONTRATO_CANTIDADES_PRODUCCION.md) · [Detalle de orden de la #197](https://github.com/Matiasnm14/optifactory/issues/197)
- Un avance ordinario nuevo corresponde a una orden `EN_PRODUCCION`. La API devuelve el registro existente ante un reintento válido, aunque la orden haya cambiado de estado. Las revisiones de registros existentes siguen el flujo de corrección. [Inicio, pausa y reanudación](https://github.com/Matiasnm14/optifactory/issues/142) · [Corrección de registros](https://github.com/Matiasnm14/optifactory/issues/114)
- La #20 consume el contrato para validar el alta y la #21 calcula los acumulados confirmados. Las cantidades finales y sus justificaciones corresponden a la #131, la revisión de reservas y registros pendientes a la #132 y el registro del responsable y el motivo a la #134. [#20](https://github.com/Matiasnm14/optifactory/issues/20) · [#21](https://github.com/Matiasnm14/optifactory/issues/21) · [#131](https://github.com/Matiasnm14/optifactory/issues/131) · [#132](https://github.com/Matiasnm14/optifactory/issues/132) · [#134](https://github.com/Matiasnm14/optifactory/issues/134)

## API de finalización y revisión del resultado

Las tres rutas requieren Supervisión de Producción en el área de la orden. El servidor obtiene el responsable y la fecha de los eventos.

- `POST /api/v1/ordenes-produccion/{id}/finalizar` recibe `X-Revision-Ejecucion` y un cuerpo opcional con `motivo`. Desde `PAUSADA`, el motivo es obligatorio. El cambio a `FINALIZADA` y el evento `FINALIZAR` se guardan en la misma transacción. Una revisión de ejecución vencida o un estado incompatible devuelve `409`. El reporte final puede confirmarse después de finalizar.
- `GET /api/v1/ordenes-produccion/{id}/revision-final` devuelve el evento de finalización cuando existe, el acumulado oficial con su unidad y la justificación vigente. La diferencia es `aceptadas − cantidadObjetivo` cuando el resultado está confirmado y el objetivo consta. Un resultado pendiente o un objetivo desconocido se distinguen de una diferencia de cero.
- `PUT /api/v1/ordenes-produccion/{id}/revision-final/justificacion` recibe `revisionEsperada`, `ultimaCorreccionIdEsperada`, `justificacionAnteriorId` y `motivo`. El ID de corrección y el de justificación previa se envían como `null` cuando no existen. Requiere una orden `FINALIZADA` con resultado confirmado y diferencia. Una corrección posterior invalida la justificación para la revisión vigente y conserva el evento anterior. Un reenvío del mismo motivo por el mismo supervisor para el resultado vigente devuelve la justificación existente. Guardar el motivo conserva el estado `FINALIZADA`.

### Revisión de pendientes antes del cierre (#132)

La revisión final incluye `controlCierre`. La lista `bloqueos` está vacía cuando la orden está `FINALIZADA`, el resultado está confirmado, no quedan unidades pendientes, el objetivo consta, cualquier diferencia está justificada y no quedan reservas vigentes. Refleja los datos al momento de la consulta. La transición de cierre de la #134 debe volver a aplicar estos controles bajo el bloqueo de la orden.

La ficha muestra cuántas reservas vigentes puede consultar Supervisión en `reservasPendientesVisibles` y lleva a la gestión de materiales para resolverlas con la liberación existente. Las reservas liberadas, canceladas y consumidas están resueltas. Una reserva histórica sin estado requiere atención. Si una reserva de la orden pertenece a un lote fuera del alcance del supervisor, `RESERVAS_FUERA_DE_ALCANCE` impide el cierre y permite coordinar con quien tiene acceso. La respuesta omite el número y los datos de esas reservas. Al cancelar, el contrato permite dejar identificadas las reservas que deban revisarse o liberarse después.

### Cierre y cancelación (#134)

- `POST /api/v1/ordenes-produccion/{id}/cerrar` recibe `revisionEsperada`, `ultimaCorreccionIdEsperada` y `justificacionIdEsperada`. Los identificadores ausentes se envían como `null`. Bajo el bloqueo de la orden, se comprueban el rol, el área, los controles de la #132 y que el resultado y la justificación sean los revisados. El evento `CERRAR` guarda una copia de la meta, cantidades en representación decimal exacta, unidad, diferencia y referencias de revisión. La justificación sigue en su evento original.
- `POST /api/v1/ordenes-produccion/{id}/cancelar` recibe `estadoEsperado`, `revisionEjecucionEsperada`, `revisionProgramacionEsperada` de la consulta de revisión final y un `motivo` visible de hasta 2000 caracteres. El evento `CANCELAR` conserva las referencias de las reservas que estaban pendientes al momento de la cancelación. La gestión de materiales permite liberarlas después. Las consultas del historial exponen esas referencias solo a Supervisión y dentro de las áreas autorizadas.
- Ambas acciones devuelven `409` ante un cambio de revisión, un estado incompatible o un reintento después de completar la transición. Cada evento guarda los estados, el responsable autenticado y la fecha del servidor en la misma transacción que la orden. El alta y la liberación de reservas comparten el bloqueo de orden con estas transiciones.

## Casos para verificar

| Caso | Resultado esperado |
| --- | --- |
| Supervisor del área finaliza una orden `EN_PRODUCCION`. | Pasa a `FINALIZADA` y se registra quién la finalizó y cuándo. |
| Supervisor del área finaliza una orden `PAUSADA` con una justificación. | Pasa directamente a `FINALIZADA` y el evento conserva el motivo. Si falta la justificación, la orden sigue `PAUSADA`. |
| Orden con objetivo de 100, 110 procesadas, 100 aceptadas, 10 rechazadas y 0 pendientes. | El objetivo se cumple. El detalle de la orden muestra las cuatro cantidades. |
| Orden con objetivo de 100, 100 procesadas, 95 aceptadas, 5 rechazadas y 0 pendientes. | Faltan 5 unidades para cumplir el objetivo. Para cerrar con esa diferencia el supervisor debe justificarla. |
| Supervisor intenta cerrar con cinco unidades pendientes de revisión. | La orden sigue `FINALIZADA` hasta resolverlas. |
| Supervisor cancela una orden `PAUSADA` con motivo y reservas pendientes. | Pasa a `CANCELADA`, conserva sus avances y deja identificadas las reservas. |
| Supervisor intenta cancelar sin motivo. | Se rechaza la acción y se conserva el estado. |
| Un operario intenta registrar un avance ordinario en una orden `CERRADA`. | Se rechaza el alta y las cantidades acumuladas se conservan. |
| Una cuenta sin permiso en el área intenta ejecutar una de las acciones. | Se rechaza la acción y se conserva el estado y el historial. |
| Dos solicitudes intentan cerrar la misma orden. | Solo una efectúa el cambio. La otra encuentra la orden ya cerrada y recibe un conflicto. |
| Un supervisor del área corrige el objetivo de una orden `PROGRAMADA` que todavía no arrancó. | Puede cambiar la cantidad objetivo. La revisión de la programación considera el objetivo corregido. |
| Un supervisor intenta cambiar el objetivo después del primer inicio, incluso si la orden está `PAUSADA`. | La API rechaza la edición y conserva el objetivo con el que empezó la producción. |

## Objetivo de unidades aceptadas

La `cantidadObjetivo` indica cuántas unidades conformes se espera obtener. Al cerrar, se compara con el acumulado final de unidades aceptadas. El total procesado muestra cuántas unidades hicieron falta para obtener ese resultado. La #21 debe calcular el desglose a nivel de orden sin contar varias veces una misma unidad al pasar por distintas operaciones. [Datos actuales del alta](../../data/src/main/java/edu/upb/optifacotry/repository/dto/request/CrearOrdenProduccionRequestDto.java) · [Acumulados de la orden](https://github.com/Matiasnm14/optifactory/issues/21)

Durante la producción, el avance indica cuántas unidades aceptadas faltan para alcanzar la meta. Si al terminar queda una diferencia, el supervisor puede cerrar después de justificarla y completar los demás controles. El cierre conserva el objetivo original y la cantidad realmente alcanzada.

El supervisor del área puede corregir la cantidad objetivo en `BORRADOR` y en `PROGRAMADA` antes del primer inicio. Desde ese momento queda fija, incluso durante una pausa. La edición del objetivo y la acción de inicio deben comprobar el estado de la orden de forma transaccional para que una edición concurrente tampoco pueda cambiar una meta ya iniciada.

Si un jefe indica verbalmente que debe reducirse la producción después de arrancar, la primera entrega conserva el objetivo inicial y deja constancia de la instrucción, de quién la dio y del motivo de la diferencia al cerrar. Una modificación formal del objetivo durante la producción requeriría una acción autorizada con historial del valor original, el nuevo, el responsable y el motivo.

La #139 debe usar el mismo vocabulario de estados. La #132 debe precisar cómo se documenta la revisión de reservas y registros pendientes. [Transiciones de producción de la #139](https://github.com/Matiasnm14/optifactory/issues/139) · [Revisión de reservas y registros](https://github.com/Matiasnm14/optifactory/issues/132)
