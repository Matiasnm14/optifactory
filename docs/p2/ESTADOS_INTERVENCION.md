# Estados de una intervención

La issue [#36](https://github.com/Matiasnm14/optifactory/issues/36) define el ciclo de seguimiento de la HU-08. Una intervención representa el trabajo de mantenimiento de un equipo. Su estado es independiente del estado operativo de la máquina y de la autorización de retorno al servicio.

## Estados

| Código | Significado |
| --- | --- |
| `PENDIENTE` | La intervención existe y aún no tiene técnico asignado. |
| `ASIGNADA` | Tiene técnico y está preparada para iniciar el trabajo. |
| `EN_CURSO` | El técnico está ejecutando el trabajo. |
| `EN_ESPERA` | El trabajo comenzó, pero está detenido temporalmente a la espera de poder continuar. |
| `COMPLETADA` | El trabajo tiene verificación y resultado registrados; no implica que la máquina esté autorizada para volver al servicio. |

El estado inicial es `PENDIENTE`. Cuando la creación y la asignación se realizan en la misma operación, se registra también la transición a `ASIGNADA`; no se omite el historial. El código de estado se almacena tal como figura en la tabla.

## Transiciones permitidas

| Desde | Hacia | Condición |
| --- | --- | --- |
| `PENDIENTE` | `ASIGNADA` | Se registran máquina, solicitud de origen, técnico, prioridad y fecha objetivo, según [#37](https://github.com/Matiasnm14/optifactory/issues/37). |
| `ASIGNADA` | `EN_CURSO` | Comienza el trabajo de mantenimiento. |
| `EN_CURSO` | `EN_ESPERA` | El trabajo se interrumpe temporalmente. |
| `EN_ESPERA` | `EN_CURSO` | Se reanuda el trabajo. |
| `EN_CURSO` | `COMPLETADA` | Se han registrado la verificación y el resultado, según [#39](https://github.com/Matiasnm14/optifactory/issues/39). |

Una transición al mismo estado o a otro estado no indicado se rechaza. `COMPLETADA` no tiene transiciones de salida definidas. Cancelación y reapertura no forman parte del ciclo establecido aquí; deben acordarse antes de introducirlas.

## Datos y trazabilidad

- La intervención conserva su máquina, solicitud, técnico, prioridad y fecha objetivo. El trabajo permite registrar diagnóstico, actividades y repuestos utilizados; estos últimos corresponden a [#38](https://github.com/Matiasnm14/optifactory/issues/38).
- En cada cambio se conservan intervención, estado anterior, estado nuevo, responsable y fecha. Para el registro inicial, el estado anterior es nulo y el nuevo es `PENDIENTE`. El responsable se deriva de la identidad autenticada y la fecha la establece el servidor.
- Los campos actuales `estado`, `diagnostico`, `actividades`, `resultado` y `verificacion` están en `intervenciones`; `historial_estados_intervencion` ya dispone de las columnas para estado anterior y nuevo, responsable y fecha. La causa de una espera no tiene columna específica; no se debe afirmar que queda guardada hasta acordar su almacenamiento.
- La actualización del estado y la escritura del historial deben hacerse en una transacción. Las reglas de rol y alcance deben respetar la [matriz de permisos](../p4/MATRIZ_PERMISOS.md): mantenimiento registra intervenciones dentro de sus áreas, y la liberación para retorno corresponde al responsable de mantenimiento según [#64](https://github.com/Matiasnm14/optifactory/issues/64).
- `COMPLETADA` no actualiza por sí sola la disponibilidad de la máquina ni autoriza su retorno. Las comprobaciones y la decisión de retorno se desarrollan en las issues #64, #65 y #66.

## Alcance de esta definición

El enum `EstadoIntervencion` contiene los códigos y transiciones permitidas. La issue #37 implementa el alta asignada y registra sus dos estados iniciales; la #38 registra trabajo e inicia la intervención; la #39 incorpora la verificación, el resultado y las transiciones posteriores. Los registros históricos con estados nulos o distintos de estos códigos no se convierten automáticamente.

## Alta y asignación

`POST /api/v1/intervenciones` requiere `maquinaId`, `solicitudId`, `tecnicoId`, `prioridad` y `fechaObjetivo`. El técnico debe estar activo y ser visible en las áreas del usuario; la máquina también debe ser visible y corresponder a la máquina de la solicitud o de su parada. Si ambas relaciones existen, las dos deben corresponder. Los roles `MANTENIMIENTO` y `RESPONSABLE_MANTENIMIENTO` pueden realizar el alta dentro de su alcance.

El servidor crea la intervención como `ASIGNADA` y guarda el inicio `PENDIENTE` y la transición a `ASIGNADA` con responsable y fecha en la misma transacción. El alta no acepta un estado ni datos de trabajo enviados por el cliente. `PUT /api/v1/intervenciones/{id}` recibe únicamente `tecnicoId`, `prioridad` y `fechaObjetivo` y permite ajustar esos campos mientras la intervención está `ASIGNADA`. Cada cambio de asignación queda auditado con el usuario y los valores anteriores y nuevos; no existe una operación de borrado de la intervención. La máquina y la solicitud de origen permanecen vinculadas al historial, y el estado y los datos de trabajo se modifican mediante sus operaciones específicas.

Las personas de mantenimiento autorizadas por área pueden registrar trabajo aunque no sean el técnico asignado. El técnico debe ser una persona activa en el área, sin requerir una cuenta de usuario. Se permiten varias intervenciones por solicitud, incluso si está atendida; la atención de la solicitud es una operación independiente. La prioridad es texto obligatorio y la fecha objetivo puede estar en el pasado. El historial presenta primero la asignación y después el estado inicial cuando comparten fecha.

## Registro del trabajo

`POST /api/v1/intervenciones/{id}/trabajos` registra diagnóstico, actividades y una lista opcional de repuestos. Cada repuesto indica `articuloId` y una `cantidad` positiva. Se conserva la unidad del artículo al momento del registro. Si el mismo artículo se utiliza desde varios almacenes o lotes, se envía una línea por origen. La identidad y la fecha provienen del servidor. `GET /api/v1/intervenciones/{id}/trabajos` devuelve el historial paginado para usuarios de mantenimiento con acceso a todas las áreas relacionadas.

Cada petición incluye una `claveOperacion` UUID elegida por el cliente. Repetir la misma clave y los mismos datos devuelve el trabajo anterior; reutilizarla con datos distintos produce un conflicto. El primer trabajo cambia una intervención `ASIGNADA` a `EN_CURSO` y registra el responsable y la fecha de la transición. Se permiten nuevos registros mientras está `EN_CURSO`. La intervención conserva el diagnóstico y las actividades del registro más reciente, y el historial conserva los anteriores.

Cada repuesto nuevo requiere `almacenId` y, para artículos que usan lotes, `loteId`. El alta registra una salida por artículo, almacén y lote, con el mismo responsable y la intervención del trabajo. Si al menos una salida no se puede aplicar, se revierte el trabajo completo y todas sus salidas. El historial devuelve el almacén, el lote y el identificador del movimiento por repuesto. Los repuestos históricos sin movimiento vinculado se conservan sin aplicar descuentos retroactivos.

## Verificación y finalización

Los roles `MANTENIMIENTO` y `RESPONSABLE_MANTENIMIENTO`, dentro de todas las áreas autorizadas de la intervención, pueden usar `POST /api/v1/intervenciones/{id}/esperar` y `/reanudar` para alternar entre `EN_CURSO` y `EN_ESPERA`. Cada cambio conserva estado anterior y nuevo, usuario autenticado y fecha del servidor.

`POST /api/v1/intervenciones/{id}/completar` exige los campos de texto no vacíos `verificacion` y `resultado`. La intervención debe estar `EN_CURSO` y tener al menos un trabajo registrado; los datos, el cambio a `COMPLETADA` y su historial se guardan en una sola transacción. Los estados históricos sin un código reconocido o sin trabajos registrados no se completan automáticamente: requieren revisión previa.

`GET /api/v1/intervenciones/{id}/historial-estados` consulta el historial paginado con el mismo alcance de áreas. Las transiciones no autorizadas o repetidas se rechazan. Completar la intervención no libera la máquina ni actualiza su disponibilidad; el retorno al servicio se aborda en #64, #65, #66 y #67.
