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

Para consumir material en reproceso se registra una `SALIDA` con `reprocesoId` y el `operacionOrdenId` autorizado. El movimiento mantiene las validaciones de Producción y solo puede usar la cantidad restante de esa autorización. Si se revierte mediante `DEVOLUCION`, el saldo retornado vuelve a quedar restringido. Calidad decide sobre el remanente mediante una disposición con `reprocesoOrigenId`. Esa decisión no vuelve a restar cantidad del saldo pendiente original. Una devolución a proveedor o un descarte ya confirmado conserva su salida en el historial.

## Permisos y ámbitos

| Acción | Rol | Área |
| --- | --- | --- |
| Bloquear o decidir | `CALIDAD` | Área del lote. |
| Consultar bloqueos e historial | `CALIDAD`, `INVENTARIO` | Área del lote. |
| Confirmar descarte o devolución a proveedor | `INVENTARIO` | Área del lote y el contexto del movimiento. |
| Consultar materiales disponibles para una operación | `OPERACION`, `SUPERVISION_PRODUCCION` | Área de la orden. La consulta solo incluye artículos de la receta de esa operación. |

El lote producido hereda `ordenes_produccion.area_id`, incluso cuando la orden está sin línea. Para lotes sin orden, Inventario asigna el área explícita mediante `areaId` al dar de alta el lote. Quien registra el lote debe tener esa área asignada. Los lotes históricos sin ámbito verificable quedan fuera del flujo de Calidad, y sus bloqueos siguen afectando el saldo. Los historiales y totales paginados respetan el área. [Matriz de permisos](MATRIZ_PERMISOS.md)

## Usos y cruce de reservas

Los usos admitidos son `RESERVA`, `CONSUMO_PRODUCCION`, `CONSUMO_MANTENIMIENTO` y `SALIDA_GENERAL`. El uso predeterminado de `GET /api/v1/existencias-inventario` es `RESERVA`. Los usos históricos nulos o no reconocidos restringen todos los usos. Un bloqueo histórico sin almacén aplica en los almacenes donde el lote tiene saldo positivo. Una cantidad ya asignada a reproceso o a una salida pendiente también se excluye de los demás usos hasta completar esa decisión.

Para confirmar el cruce, Calidad envía `reservaId` al crear el bloqueo y confirma que todas las unidades de ese registro corresponden a esa reserva. La reserva debe estar vigente, corresponder al mismo artículo, almacén y lote, y tener saldo aún sin cruce confirmado. Si solo parte del material bloqueado coincide con la reserva, se registra esa parte en un bloqueo separado. Una reserva vinculada conserva cantidad y referencias. Se puede cerrar la reserva con el permiso vigente de Inventario. Las salidas por disposición o reproceso de esas unidades requieren que la reserva haya dejado de estar vigente.

Con un cruce confirmado, la cantidad común se suma una vez al cálculo de disponibilidad de #50. Se informa `NO_VERIFICADO` cuando quedan reservas y bloqueos cuyo cruce no se puede determinar. El mínimo garantizado descuenta ambos saldos restantes. Las reservas sin lote se cuentan una vez en el total artículo–almacén, y los mínimos por lote comparten ese límite.

| Caso | Existencias | Restricción | Saldo utilizable para el uso |
| --- | ---: | ---: | ---: |
| Bloquear 30 de 100 | 100 | 30 | 70 |
| Liberar 10 del bloqueo | 100 | 20 | 80 |
| Autorizar reproceso de 8 | 100 | 20 | 80 para consumo ordinario |
| Confirmar descarte de 5 | 95 | 15 | 80 |

Con 100 físicas, una reserva de 30 y un bloqueo de 20, el mínimo garantizado es 50 si se desconoce el cruce. Si las 20 bloqueadas están confirmadas dentro de la reserva, hay 70 disponibles.

## API y reintentos

- `POST /api/v1/bloqueos-lote` recibe `loteId`, `almacenId`, `cantidad`, `usosRestringidos`, `motivo`, `claveOperacion` y el `reservaId` opcional.
- `POST /api/v1/disposiciones-lote` recibe `bloqueoId`, `decision`, `cantidad`, `justificacion` y `claveOperacion`. `REPROCESO` requiere `operacionOrdenId`. Para disponer de unidades ya asignadas, se envía `reprocesoOrigenId`.
- `POST /api/v1/disposiciones-lote/{id}/confirmar` recibe `claveOperacion`. Ejecuta toda la cantidad pendiente de esa disposición y devuelve el movimiento vinculado.
- `GET /api/v1/disposiciones-lote?bloqueoId=…` consulta el historial por bloqueo. Se conservan justificación, actor y fecha tanto de la decisión como de la confirmación.
- `GET /api/v1/operaciones-orden/{id}/disponibilidad-materiales` expone el saldo para consumo ordinario de esa operación.

El mismo actor que reenvía una clave con un comando equivalente obtiene el identificador y los datos de registro originales. Si cambia el comando, recibe `409`. Al confirmar la salida se vincula el movimiento dentro de la misma transacción. Las altas de Calidad, los movimientos y las reservas comparten el bloqueo por artículo.

Las decisiones de ámbito, reproceso y confirmación de este documento se implementan sobre los contratos publicados de P3 y las rutas de consumo disponibles en P1. La revisión conjunta queda en el PR de esta HU.
