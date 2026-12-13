# Inicio, pausa y reanudación de una orden

La #139 define las acciones permitidas durante la ejecución de una orden y quién puede realizarlas. La #142 implementa las acciones de la API. [Tarea #139](https://github.com/Matiasnm14/optifactory/issues/139) · [HU-34](https://github.com/Matiasnm14/optifactory/issues/137) · [Tarea #142](https://github.com/Matiasnm14/optifactory/issues/142)

## Autorización y relevo de turnos

Puede ejecutar las tres acciones cualquier usuario activo con el rol `OPERACION` y acceso vigente al área de la orden. La autorización se comprueba al ejecutar cada acción. La orden puede iniciarse en un turno y pausarse o reanudarse en otro. Cada evento identifica al operario que efectivamente ejecutó la acción, con independencia del responsable que inició la orden o del turno programado.

## Transiciones permitidas

| Acción | Estado de origen | Estado de destino | Condiciones |
| --- | --- | --- | --- |
| Iniciar | `PROGRAMADA` | `EN_PRODUCCION` | La orden debe tener una línea activa de su área y debe poder comenzar conforme a las restricciones de seguridad vigentes. |
| Pausar | `EN_PRODUCCION` | `PAUSADA` | El operario debe registrar un motivo no vacío. |
| Reanudar | `PAUSADA` | `EN_PRODUCCION` | La orden debe tener una línea activa de su área y debe poder continuar conforme a las restricciones de seguridad vigentes. |

Una suspensión de Seguridad Industrial que impida operar en el alcance de la orden debe resolverse por el flujo de seguridad antes de iniciar o reanudar la producción. La autorización para levantar esa suspensión corresponde a `SEGURIDAD_INDUSTRIAL`. [Matriz de roles y permisos](../p4/MATRIZ_PERMISOS.md)

Asignar una línea a una orden en `BORRADOR` conserva el estado. El flujo de programación de la #16 debe proporcionar el estado `PROGRAMADA` para iniciar desde la API. Después del primer inicio, el objetivo queda fijo durante la ejecución, incluidas las pausas. La finalización, el cierre y la cancelación siguen su contrato. [Programación #16](https://github.com/Matiasnm14/optifactory/issues/16) · [Reglas de finalización, cierre y cancelación](CONTRATO_TRANSICIONES_CIERRE_ORDEN.md)

## Registro y concurrencia

- El servidor guarda el tipo de acción, el estado anterior y el nuevo, el responsable autenticado, la fecha y el motivo cuando corresponda. El modelo `EventoOrden` ya contiene esos datos. [Modelo de evento](../../data/src/main/java/edu/upb/optifacotry/repository/entity/EventoOrden.java)
- El cambio de estado y el evento se guardan en una misma transacción. Si el estado de origen ya cambió, la acción devuelve un conflicto y conserva el historial. Dos solicitudes simultáneas para la misma transición deben generar un solo evento.
- Con la #142, las altas ordinarias de avances y los reportes parciales se aceptan en `EN_PRODUCCION`. Un reintento válido de un reporte guardado devuelve el registro original aunque haya cambiado el estado. El resultado global final conserva sus propias reglas. [Contrato de cantidades](CONTRATO_CANTIDADES_PRODUCCION.md)

## API de ejecución

| Solicitud | Cuerpo |
| --- | --- |
| `POST /api/v1/ordenes-produccion/{id}/iniciar` | Sin cuerpo. |
| `POST /api/v1/ordenes-produccion/{id}/pausar` | `{"motivo":"Cambio de turno"}` |
| `POST /api/v1/ordenes-produccion/{id}/reanudar` | Sin cuerpo. |

Para ejecutar una acción, el cliente envía en `X-Revision-Ejecucion` la `revisionEjecucion` que recibió al consultar la ejecución. Una orden sin eventos de ejecución comienza en revisión `0`. Cada acción aceptada incrementa la revisión y devuelve el nuevo valor en el mismo encabezado. Si otra acción ya cambió la revisión, el servidor devuelve `409`, aun cuando la orden volvió al estado anterior. El cliente vuelve a consultar y deja que el operario decida si desea ejecutar una acción nueva. Un encabezado ausente o inválido devuelve `400`.

Cada acción exitosa devuelve `200` con la orden actualizada. Un estado de origen distinto o una suspensión aplicable devuelve `409`. Una suspensión por área abarca las órdenes del área, una suspensión por línea abarca las de esa línea y una suspensión por operación afecta a la orden de esa operación. El motivo de una pausa se envía como una cadena JSON con contenido visible y admite hasta 2000 caracteres. Se guarda sin espacios ordinarios en los extremos. Un valor de otro tipo, sin contenido visible o por encima del límite devuelve `400`.

Si al iniciar o reanudar hay otra orden `EN_PRODUCCION` en esa línea, la API devuelve `409` con el código `LINEA_COMPARTIDA_REQUIERE_CONFIRMACION` y el UUID `lineaId`. Después de comprobar que la máquina está libre, el operario puede repetir la acción con la misma revisión y enviar ese UUID en `X-Confirmar-Linea-Compartida`. Si la orden cambió de línea, la API rechaza la confirmación anterior con `409` y devuelve la línea actual, incluso si está libre. Ambos avisos conservan el estado y la revisión. Si la línea sigue compartida al confirmar, el evento guarda `lineaCompartidaConfirmada` y `lineaId` en `detalle`. El servidor vuelve a validar permisos, revisión y suspensiones. La asignación de máquinas sigue a cargo del operario.

`GET /api/v1/ordenes-produccion/{id}/ejecucion` devuelve `estado`, `revisionEjecucion`, `inicioReal`, `ultimaPausa` (con `ocurridaEn` y `motivo`) y `ultimaReanudacionEn` en una misma lectura. Pueden consultarlo Operación y Supervisión de Producción con acceso al área de la orden. Las fechas salen de los eventos registrados por el servidor. Un dato de fecha queda en `null` hasta que exista un evento de ejecución con fecha, también para las órdenes históricas sin ese registro.

`GET /api/v1/ordenes-produccion/{id}/ejecucion/historial` devuelve los eventos `INICIAR`, `PAUSAR` y `REANUDAR` con la fecha, el responsable, los estados y el motivo cuando consta. Acepta `page` y `size`, con 20 eventos por página por defecto. Ordena por fecha descendente, coloca las fechas desconocidas al final y desempata por UUID descendente.

Operación y Supervisión de Producción pueden consultar el historial de órdenes de su área. Una orden inexistente o fuera de alcance devuelve `404`. Una orden visible sin eventos devuelve una página vacía. La consulta del historial y el resumen de fechas usan los mismos eventos de ejecución.

## Casos de aceptación

| Caso | Resultado esperado |
| --- | --- |
| Una operaria del área inicia la orden y otro operario autorizado la pausa y la reanuda en el turno siguiente. | La orden sigue su ciclo y cada evento conserva el responsable real. |
| Una cuenta sin `OPERACION` o un operario de otra área intenta ejecutar una acción. | Se rechaza la acción y se mantiene el estado previo y su historial. |
| Se intenta iniciar una orden en borrador o pausar una orden sin indicar un motivo. | Se rechaza la acción. Se puede reintentar la pausa con un motivo válido. |
| Se intenta reanudar una orden con una suspensión de seguridad aplicable. | Se bloquea la reanudación hasta que Seguridad Industrial levante la suspensión. |
| Llegan dos solicitudes para reanudar la misma orden pausada. | Solo una cambia el estado y guarda el evento. |
| Se reenvía una pausa después de que otro operario reanudó la orden. | La revisión anterior devuelve `409` y el historial conserva una sola pausa. |
| Se intenta guardar un avance nuevo mientras la orden está pausada y se vuelve a enviar un reporte existente. | El alta nueva se rechaza. El reintento válido devuelve el reporte existente. |

La #142 implementa las transiciones y sus eventos. La #143 cubre la consulta de fechas y motivos y la #145 cubre el historial paginado de ejecución de la orden. [Tarea #143](https://github.com/Matiasnm14/optifactory/issues/143) · [Tarea #145](https://github.com/Matiasnm14/optifactory/issues/145)
