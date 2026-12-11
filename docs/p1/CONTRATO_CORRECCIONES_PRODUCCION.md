# Permisos y datos corregibles en producción

La #116 define las reglas que debe aplicar el registro de correcciones de la HU-36. La corrección se aplica a un registro existente, exige un motivo y conserva el historial. [Tarea #116](https://github.com/Matiasnm14/optifactory/issues/116) · [HU-36](https://github.com/Matiasnm14/optifactory/issues/114)

## Quién puede corregir

Un usuario activo con rol vigente `SUPERVISION_PRODUCCION` puede confirmar correcciones ordinarias para órdenes de sus áreas. La API resuelve el rol y el área al confirmar, a partir de la sesión y de la orden vinculada al registro. Si el registro histórico carece de una orden identificable, la API informa que hace falta revisar su vínculo antes de autorizar una corrección.

El rol `OPERACION` permite registrar avances. La autorización de correcciones corresponde a Supervisión de Producción. [Matriz de permisos](../p4/MATRIZ_PERMISOS.md)

## Datos corregibles

| Dato | Regla |
| --- | --- |
| Procesadas, aceptadas, rechazadas y pendientes | El supervisor declara el desglose completo que debe quedar vigente. Todas las cantidades son decimales no negativas y las categorías suman las procesadas. |
| Motivo | Es obligatorio para cada corrección. Permite explicar tanto un error de carga como una reclasificación. |
| Identidad del registro y contexto | Se conservan el identificador original, la orden, la operación de origen, la línea, el turno, el responsable original, la fecha original y la unidad. |
| Historial de la corrección | El servidor obtiene el autor y la fecha. Conserva el desglose vigente anterior, el nuevo y el motivo, vinculados al registro original. |

Un dato histórico desconocido se conserva como desconocido en el valor anterior. El nuevo desglose debe quedar completo para aplicarlo. [Contrato de cantidades](CONTRATO_CANTIDADES_PRODUCCION.md)

## Estado de la orden

| Estado | Tratamiento de una corrección |
| --- | --- |
| `EN_PRODUCCION`, `PAUSADA` o `FINALIZADA` | Supervisión del área puede corregir un registro existente. La corrección conserva el estado de la orden. |
| `BORRADOR` o `PROGRAMADA` | Un avance histórico ya guardado se puede corregir si se puede verificar su orden y área. La corrección conserva el estado y el registro originales. |
| `CERRADA` | Un supervisor con habilitación especial vigente para el área puede aplicar la corrección directamente. La orden permanece cerrada. |
| `CANCELADA` | El flujo ordinario conserva el historial y rechaza nuevas correcciones. |

La habilitación para corregir órdenes cerradas es explícita y se asigna por usuario y área. El servidor verifica al aplicar la corrección la cuenta activa, el rol vigente de Supervisión de Producción, el acceso al área y la habilitación especial para esa misma área. Un supervisor habilitado en un área conserva únicamente los permisos ordinarios en las demás áreas que tiene asignadas.

La administración de permisos registra el alta y el retiro de la habilitación con auditoría. El supervisor habilitado aplica la corrección en un solo paso. El historial identifica al supervisor, la habilitación utilizada, el motivo y los valores anterior y nuevo. La #117 definirá cómo se representa y consulta esa habilitación. [Matriz de permisos](../p4/MATRIZ_PERMISOS.md) · [Reglas de cierre](CONTRATO_TRANSICIONES_CIERRE_ORDEN.md)

## Qué resultado se corrige

- **Avance por operación.** La corrección actualiza el valor vigente del avance y conserva su historial. El reporte global sigue siendo la fuente del acumulado de la orden.
- **Reporte global.** Corregir sus cantidades requiere identificar ese reporte de forma explícita. Si es el resultado final, el nuevo desglose conserva cero pendientes. La corrección de ese reporte es la que puede modificar el acumulado vigente de la orden.

Al crear la porción raíz de un lote desde un avance por operación se usa el total procesado vigente del avance. Si el avance ya tiene una porción raíz, el total corregido debe coincidir con la cantidad registrada de esa raíz. Se pueden reclasificar las cantidades conservando ese total. La raíz, sus divisiones y sus pasos conservan su historial.

La #117 define el registro de ambos orígenes en este contrato. La #120 implementa la persistencia del historial y la #119 actualiza el acumulado afectado una sola vez. [#117](https://github.com/Matiasnm14/optifactory/issues/117) · [#120](https://github.com/Matiasnm14/optifactory/issues/120) · [#119](https://github.com/Matiasnm14/optifactory/issues/119)

## Casos de aceptación

| Caso | Resultado esperado |
| --- | --- |
| Un supervisor del área reclasifica un avance de 95 aceptadas y 5 rechazadas a 96 aceptadas y 4 rechazadas, con motivo. | El registro original y ambas distribuciones aparecen en el historial. El total vigente sigue en 100. |
| La cuenta solo tiene rol de Operación, carece de alcance en el área o perdió el permiso después de iniciar la solicitud. | La corrección se rechaza. |
| Se intenta cambiar la operación, la unidad o el autor original, se omite el motivo o las cantidades no cuadran. | La corrección se rechaza y las cantidades vigentes se conservan. |
| Un supervisor del área tiene la habilitación vigente para una orden cerrada y presenta un desglose válido con motivo. | Puede aplicar la corrección directamente. La orden queda cerrada y el historial identifica al supervisor y la habilitación utilizada. |
| El supervisor tiene acceso a la orden cerrada, pero su habilitación especial fue retirada o corresponde a otra área. | La corrección se rechaza y el resultado vigente se conserva. |
| Se corrige un avance de una orden con reporte global confirmado. | El historial del avance refleja la corrección y el reporte global conserva su revisión. |

## Diseño del registro de corrección

### Consulta y solicitud

`GET /api/v1/correcciones-produccion/contexto?tipoOrigen=...&origenId=...` devuelve el identificador y el estado de la orden, la unidad, las cantidades vigentes y `ultimaCorreccionId`. Si aún no hay una corrección, ese identificador vale `null`. Los dos tipos de origen son `AVANCE_OPERACION` y `REPORTE_GLOBAL`. La consulta requiere Supervisión de Producción en el área de la orden.

`POST /api/v1/correcciones-produccion` recibe la selección y la corrección en un solo envío. Ejemplo de un reporte global con el que se cuentan 96 aceptadas y 4 rechazadas:

```json
{
  "tipoOrigen": "REPORTE_GLOBAL",
  "origenId": "b36aef06-5145-4b18-a293-1f6401f741a9",
  "ultimaCorreccionIdEsperada": null,
  "claveOperacion": "fc6fb331-9aa5-49e2-affc-d34ebbc58e40",
  "cantidades": {
    "procesadas": 100,
    "aceptadas": 96,
    "rechazadas": 4,
    "pendientes": 0
  },
  "motivo": "La inspección confirmó que una pieza quedó clasificada por error"
}
```

El cliente debe enviar `ultimaCorreccionIdEsperada` explícitamente. La primera corrección envía `null` y las siguientes envían el identificador leído en el contexto. El servidor toma los valores anteriores del desglose vigente, con sus datos desconocidos si los hay. El responsable, la fecha y la habilitación utilizada también se obtienen en el servidor. El tipo de origen se valida antes de resolver su identificador.

### Persistencia y habilitación especial

- Reutilizar `correcciones_produccion`, conservar su referencia `registro_id` y agregar una referencia a `reportes_avance_orden`. Una corrección nueva tiene exactamente una de las dos referencias. La identidad y las cantidades originales del avance o reporte se conservan.
- Guardar una revisión por origen y una clave de operación única para cada corrección nueva. El historial guarda el desglose anterior y el nuevo, el motivo, el responsable y la fecha. Para una orden cerrada, también guarda la referencia a la habilitación con la que se confirmó.
- Antes de aplicar restricciones a filas existentes, verificar si hay correcciones antiguas sin origen o con el desglose incompleto. Conservarlas en el historial con sus valores originales y aplicar la regla de origen único a las altas nuevas. Mantener los campos existentes de lectura al agregar la referencia al nuevo tipo.
- Registrar la habilitación por usuario y área con su identificador, quién la otorgó, cuándo y, al retirarla, quién la retiró y cuándo. Debe haber como máximo una habilitación vigente por usuario y área. La gestión de la habilitación sigue la autorización y auditoría de Administración. El permiso de escritura sigue requiriendo el rol de Supervisión y acceso vigente al área de la orden.

Administración consulta y otorga las habilitaciones con `GET` y `POST /api/v1/correcciones-produccion/habilitaciones-orden-cerrada`. El alta recibe `usuarioId` y `areaId`. `DELETE /api/v1/correcciones-produccion/habilitaciones-orden-cerrada/{id}` registra su retiro y conserva la fila para el historial de las correcciones que la usaron.

La V26 conserva las correcciones previas en el historial con su revisión vacía. La primera revisión numerada de cada origen toma el desglose anterior del avance o reporte original. El motivo de una corrección admite hasta 2000 caracteres.

### Validación y concurrencia

1. Resolver el avance o reporte y comprobar su orden y área. Para un origen fuera del alcance se aplica la misma respuesta que para un origen inexistente. Si falta el rol de Supervisión o la habilitación especial para una orden cerrada visible, rechazar la escritura.
2. Resolver un reintento antes de comprobar la revisión esperada. La misma clave, el mismo actor y la misma solicitud devuelven la corrección original si el actor conserva acceso a consultarla. Si la habilitación especial se revocó, puede consultar la corrección ya guardada. Una corrección nueva requiere una habilitación vigente. La misma clave con otra solicitud devuelve `409`.
3. Al aplicar un cambio nuevo, comprobar en la misma transacción el estado vigente, la habilitación especial cuando corresponda y la última corrección esperada. Usar el bloqueo de la orden compartido con el registro de avances y reportes, respetando el orden de bloqueo de esos flujos. La comprobación de la habilitación y su retiro deben quedar serializados. Si se intenta corregir un reporte global, comprobar también que siga siendo el reporte vigente de la orden.
4. Validar las cantidades y el motivo. La corrección de un reporte final requiere cero pendientes. Guardar la corrección como una entrada de historial. El resultado vigente usa el registro original y su última corrección aplicada. La #119 aplica ese desglose al consultar el acumulado del reporte global vigente y conserva su confirmación. El alta de un reporte nuevo comprueba la revisión del reporte y la corrección que el operario consultó. [Contrato de cantidades](CONTRATO_CANTIDADES_PRODUCCION.md)

| Resultado de la API | Significado |
| --- | --- |
| `201` | Se registró la corrección o se devolvió el mismo resultado de un reintento equivalente. |
| `400` | Tipo de origen inválido, cantidades inconsistentes o incompletas, motivo vacío o falta una referencia obligatoria de la solicitud. |
| `403` | La cuenta carece del rol requerido o de habilitación especial para la orden cerrada visible. |
| `404` | El origen no existe o está fuera del alcance del usuario. |
| `409` | Cambió la revisión, otro reporte global pasó a estar vigente, la clave ya corresponde a otro envío o el estado o el vínculo del origen impiden aplicar la corrección. |

### Casos de aceptación del registro

| Caso | Resultado esperado |
| --- | --- |
| Dos supervisores corrigen el mismo valor vigente con claves distintas. | Solo uno aplica su corrección. El segundo recibe `409` y puede volver a consultar el contexto. |
| Se pierde la respuesta de una corrección ya guardada y el supervisor reintenta el mismo envío. | La API devuelve el registro original y queda una sola corrección en el historial. |
| La habilitación especial se retira antes de aplicar la corrección de una orden cerrada. | La corrección nueva se rechaza. Las correcciones previas son consultables según el alcance vigente. |
| Se corrige un reporte final vigente con autorización. | Se conserva el reporte final original. El nuevo desglose queda vinculado al original y no contiene pendientes. |
| Se solicita corregir un reporte global después de que se guardó otro más reciente. | La solicitud queda desactualizada y no modifica el acumulado. |
| Un supervisor intenta consultar o corregir un origen de otra área. | La API no muestra el contexto ni aplica una corrección. |

El diseño se entrega en la #117. El cambio de esquema y el guardado del historial corresponden a la #120, y la actualización del acumulado vigente corresponde a la #119.
