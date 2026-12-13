# HU-18 · Bloqueos y disposiciones de lotes

El control usa el saldo físico confirmado del artículo, almacén y lote. Todas las cantidades se expresan en la unidad del artículo. Calidad puede restringir unidades reservadas, pues el bloqueo y la reserva cumplen funciones distintas. Los bloqueos vigentes para cualquier uso consumen el cupo de bloqueo de ese lote. [Disponibilidad de Inventario](../p3/CONTRATO_DISPONIBILIDAD_INVENTARIO.md) · [Movimientos de Inventario](../p3/CONTRATO_MOVIMIENTOS_INVENTARIO.md)

## Decisiones y saldo

| Operación | Restricción | Saldo físico |
| --- | --- | --- |
| Bloquear | Restringe la cantidad para los usos indicados. | Se conserva. |
| `LIBERACION` | Retira la restricción de la cantidad liberada. | Se conserva. |
| `REPROCESO` | Asigna una cantidad a una operación de orden del área del lote. La parte asignada queda reservada para ese reproceso. | Se conserva al autorizar. |
| `DEVOLUCION` a proveedor | La cantidad permanece restringida hasta confirmar la salida. | La confirmación registra una `SALIDA`. |
| `DESCARTE` | La cantidad permanece restringida hasta confirmar la salida. | La confirmación registra una `SALIDA`. |

Un bloqueo conserva su cantidad original, el saldo pendiente de decisión, la asignación de reproceso disponible, las salidas pendientes y la restricción por uso. `PENDIENTE` indica que todavía falta decidir toda la cantidad. `PARCIAL` indica que ya hubo decisiones o movimientos y quedan unidades restringidas. `CERRADO` indica que la restricción vigente llegó a cero. `NO_VERIFICADO` identifica cantidades históricas inválidas.

El detalle y el listado de bloqueos y disposiciones devuelven `cantidad: null` y conservan el valor original en `cantidadNoFinita` para `NaN`, `Infinity` y `-Infinity`. Una cantidad negativa finita se devuelve como número. Una disposición histórica con cantidad inválida aparece como `NO_VERIFICADA` y queda fuera de los saldos de decisión y conciliación.

Para consumir material en reproceso se registra una `SALIDA` con `reprocesoId` y el `operacionOrdenId` autorizado. El movimiento mantiene las validaciones de Producción y solo puede usar la cantidad restante de esa autorización. Si se revierte mediante `DEVOLUCION`, el saldo retornado vuelve a quedar restringido. Calidad decide sobre el remanente mediante una disposición con `reprocesoOrigenId`. Esa decisión no vuelve a restar cantidad del saldo pendiente original. Una devolución a proveedor o un descarte ya confirmado conserva su salida en el historial.

La orden y la operación del catálogo quedan fijas al autorizar el reproceso, incluso después de consumir la cantidad autorizada. Los cambios de secuencia y estado de la operación de orden siguen disponibles.

Calidad puede autorizar un reproceso cuando la orden está `EN_PRODUCCION` y el artículo está activo y forma parte de los materiales requeridos de la operación. Al registrar un reproceso, descarte o devolución, el almacén debe estar activo y el saldo físico debe cubrir la nueva decisión y los compromisos existentes de salida o reproceso. Una disposición sobre un reproceso existente reutiliza el saldo comprometido.

El catálogo devuelve `409` al eliminar o sustituir la última entrada para un artículo y una operación mientras un reproceso tiene saldo autorizado para consumir. La protección también cubre el consumo que una devolución puede reponer en una orden en producción o pausada. Se puede corregir la cantidad por unidad de una entrada y retirar un duplicado cuando la receta conserva el artículo.

Si una salida pendiente no puede ejecutarse, Calidad puede anularla con justificación. La anulación conserva la decisión original y registra un ajuste con responsable y fecha. La cantidad vuelve al saldo pendiente de decisión del bloqueo o al saldo disponible del reproceso de origen. El saldo físico se conserva.

### Decisiones anteriores a V35

Una disposición histórica sin clave operativa que retiene una cantidad positiva se identifica con `PENDIENTE_CONCILIACION`, incluso si su tipo es nulo o desconocido. Su cantidad permanece restringida y se informa en `pendienteConciliacion` del bloqueo. V36 y V37 conservan el tipo y la cantidad originales. Una liberación histórica ya aplicada conserva su efecto.

Desde V38, las cantidades pendientes de conciliación se excluyen de todos los usos de inventario, incluida la salida general. También se descuentan del saldo físico que Calidad puede comprometer en nuevas decisiones. Después de conciliar una decisión sin salida física, el bloqueo vuelve a restringir esas unidades según sus usos originales y Calidad puede decidir sobre ellas.

- Si se acredita una salida física, Inventario vincula una `SALIDA` existente del mismo artículo, lote y cantidad, registrada desde la fecha del bloqueo cuando consta. Cuando el bloqueo identifica un almacén, la salida debe coincidir con él. Para un bloqueo sin almacén, la salida registrada acredita el almacén de esa disposición. El movimiento debe estar sin reversión ni otra disposición asociada. Para un reproceso, la evidencia debe incluir su operación de orden. La conciliación reduce la restricción y conserva el saldo físico registrado.
- Si se verifica que no hubo salida, Calidad registra esa constatación con su justificación. La cantidad vuelve al saldo pendiente de decisión y sigue restringida hasta una nueva decisión. La consulta del historial devuelve `CONCILIADA_SIN_SALIDA` o `CONCILIADA_CON_SALIDA` y el ajuste con su responsable y fecha.

## Permisos y ámbitos

| Acción | Rol | Área |
| --- | --- | --- |
| Bloquear o decidir | `CALIDAD` | Área del lote. |
| Consultar bloqueos e historial | `CALIDAD`, `INVENTARIO` | Área del lote. |
| Confirmar descarte o devolución a proveedor | `INVENTARIO` | Área del lote y el contexto del movimiento. |
| Anular una salida pendiente o conciliar sin salida | `CALIDAD` | Área del lote. |
| Conciliar con una salida registrada | `INVENTARIO` | Área del lote y el contexto del movimiento. |
| Asignar el área inicial de un lote sin origen de producción | `INVENTARIO` | Área asignada a la cuenta. |
| Consultar materiales disponibles para una operación | `OPERACION`, `SUPERVISION_PRODUCCION` | Área de la orden. La consulta solo incluye artículos de la receta de esa operación. |

El lote producido hereda `ordenes_produccion.area_id`, incluso cuando la orden está sin línea. Para lotes sin orden, Inventario asigna el área explícita mediante `areaId` al dar de alta el lote. También puede asignar el área por primera vez a un lote histórico sin origen de producción, incluso con movimientos o bloqueos registrados. La asignación conserva los datos del lote y registra el área, la cuenta y la fecha en auditoría. Calidad accede al lote desde el área asignada. Los historiales y totales paginados respetan el área. [Matriz de permisos](MATRIZ_PERMISOS.md)

Cuando el lote producido tiene movimientos o bloqueos, cambiar la orden o la operación de catálogo de su operación de origen devuelve `409`.

## Usos y cruce de reservas

Los usos admitidos son `RESERVA`, `CONSUMO_PRODUCCION`, `CONSUMO_MANTENIMIENTO` y `SALIDA_GENERAL`. El uso predeterminado de `GET /api/v1/existencias-inventario` es `RESERVA`. Los usos históricos nulos o no reconocidos restringen todos los usos. Un bloqueo histórico sin almacén aplica en los almacenes donde el lote tiene saldo positivo. Una cantidad ya asignada a reproceso o a una salida pendiente también se excluye de los demás usos hasta completar esa decisión.

Para confirmar el cruce, Calidad envía `reservaId` al crear el bloqueo y confirma que todas las unidades de ese registro corresponden a esa reserva. La reserva debe estar vigente, corresponder al mismo artículo, almacén y lote, y tener saldo aún sin cruce confirmado. Si solo parte del material bloqueado coincide con la reserva, se registra esa parte en un bloqueo separado. Una reserva vinculada conserva cantidad y referencias. Se puede cerrar la reserva con el permiso vigente de Inventario. Las salidas por disposición o reproceso de esas unidades requieren que la reserva haya dejado de estar vigente.

Con un cruce confirmado, la cantidad común se suma una vez al cálculo de disponibilidad de #50. Las reservas y bloqueos en lotes distintos tienen un cruce conocido de cero. Se informa `NO_VERIFICADO` cuando queda sin resolver un cruce que afecta el saldo consultado. El mínimo garantizado descuenta ambos saldos restantes. Las reservas sin lote se cuentan una vez en el total artículo–almacén, y los mínimos por lote comparten ese límite.

| Caso | Existencias | Restricción | Saldo utilizable para el uso |
| --- | ---: | ---: | ---: |
| Bloquear 30 de 100 | 100 | 30 | 70 |
| Liberar 10 del bloqueo | 100 | 20 | 80 |
| Autorizar reproceso de 8 | 100 | 20 | 80 para consumo ordinario |
| Confirmar descarte de 5 | 95 | 15 | 80 |

Con 100 físicas, una reserva de 30 y un bloqueo de 20, el mínimo garantizado es 50 si se desconoce el cruce. Si las 20 bloqueadas están confirmadas dentro de la reserva, hay 70 disponibles.

## API y reintentos

- `PUT /api/v1/lotes/{id}` acepta un cuerpo con solo `areaId` para asignar el área inicial del lote histórico.
- `POST /api/v1/bloqueos-lote` recibe `loteId`, `almacenId`, `cantidad`, `usosRestringidos`, `motivo`, `claveOperacion` y el `reservaId` opcional.
- `POST /api/v1/disposiciones-lote` recibe `bloqueoId`, `decision`, `cantidad`, `justificacion` y `claveOperacion`. `REPROCESO` requiere `operacionOrdenId`. Para disponer de unidades ya asignadas, se envía `reprocesoOrigenId`.
- `POST /api/v1/disposiciones-lote/{id}/confirmar` recibe `claveOperacion`. Ejecuta toda la cantidad pendiente de esa disposición y devuelve el movimiento vinculado.
- `POST /api/v1/disposiciones-lote/{id}/anular` recibe `justificacion` y `claveOperacion`. Registra el estado `ANULADA` de una salida pendiente.
- `POST /api/v1/disposiciones-lote/{id}/conciliar` recibe `justificacion`, `claveOperacion` y, cuando se acredita una salida, el `movimientoId` existente.
- `GET /api/v1/disposiciones-lote?bloqueoId=…` consulta el historial por bloqueo. Se conservan justificación, actor y fecha tanto de la decisión como de la confirmación.
- `GET /api/v1/operaciones-orden/{id}/disponibilidad-materiales` expone el saldo para consumo ordinario de esa operación.

El mismo actor que reenvía una clave con un comando equivalente obtiene el identificador y los datos de registro originales. Si cambia el comando, recibe `409`. Al confirmar la salida se vincula el movimiento dentro de la misma transacción. Las altas de Calidad, los movimientos y las reservas comparten el bloqueo por artículo.

Los motivos y justificaciones deben contener al menos un carácter visible. Un texto compuesto solo por espacios, controles, marcas de composición o caracteres invisibles devuelve `400`.

Las decisiones de ámbito, reproceso y confirmación de este documento se implementan sobre los contratos publicados de P3 y las rutas de consumo disponibles en P1. La revisión conjunta queda en el PR de esta HU.
