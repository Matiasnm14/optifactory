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

La tabla existente de correcciones está vinculada a avances por operación. La #117 debe definir cómo se identifica el origen de cada corrección y qué alcance tendrá el registro de reportes globales. La #120 conserva el historial y la #119 actualiza el acumulado afectado una sola vez. [#117](https://github.com/Matiasnm14/optifactory/issues/117) · [#120](https://github.com/Matiasnm14/optifactory/issues/120) · [#119](https://github.com/Matiasnm14/optifactory/issues/119)

## Casos de aceptación

| Caso | Resultado esperado |
| --- | --- |
| Un supervisor del área reclasifica un avance de 95 aceptadas y 5 rechazadas a 96 aceptadas y 4 rechazadas, con motivo. | El registro original y ambas distribuciones aparecen en el historial. El total vigente sigue en 100. |
| La cuenta solo tiene rol de Operación, carece de alcance en el área o perdió el permiso después de iniciar la solicitud. | La corrección se rechaza. |
| Se intenta cambiar la operación, la unidad o el autor original, se omite el motivo o las cantidades no cuadran. | La corrección se rechaza y las cantidades vigentes se conservan. |
| Un supervisor del área tiene la habilitación vigente para una orden cerrada y presenta un desglose válido con motivo. | Puede aplicar la corrección directamente. La orden queda cerrada y el historial identifica al supervisor y la habilitación utilizada. |
| El supervisor tiene acceso a la orden cerrada, pero su habilitación especial fue retirada o corresponde a otra área. | La corrección se rechaza y el resultado vigente se conserva. |
| Se corrige un avance de una orden con reporte global confirmado. | El historial del avance refleja la corrección y el reporte global conserva su revisión. |
