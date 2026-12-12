# Cantidades del registro de producción

Cada registro de avance de HU-04 declara cuánto se procesó y cómo se distribuye esa cantidad según el resultado de la revisión. El avance muestra por separado la cantidad procesada y la aceptada. [Tarea #18](https://github.com/Matiasnm14/optifactory/issues/18) · [Criterios de HU-04](https://github.com/Matiasnm14/optifactory/issues/17#issuecomment-6915680127)

| Campo | Significado |
| --- | --- |
| `total` | Cantidad procesada en este registro. |
| `aceptadas` | Parte del total que fue evaluada y cumple los criterios de calidad. |
| `rechazadas` | Parte del total que fue evaluada y rechazada. |
| `pendientes` | Parte del total que ya se procesó y todavía está pendiente de revisión. |

Cada unidad procesada pertenece a una sola categoría. Si una revisión posterior acepta parte de las unidades pendientes, esa cantidad pasa de `pendientes` a `aceptadas` y el `total` se conserva.

## Unidad y consistencia

- Las cuatro cantidades se expresan en la misma unidad, la del producto asociado a la versión de la orden. La relación va del registro a su operación de orden, de la operación a la orden y de la orden a la versión del producto.
- Un registro nuevo de HU-04 declara las cuatro cantidades como números decimales no negativos. La suma debe cumplir `total = aceptadas + rechazadas + pendientes`, con aritmética decimal exacta. El modelo ya usa `BigDecimal` en Java y `numeric` en PostgreSQL. [Solicitud de registro](../../data/src/main/java/edu/upb/optifacotry/repository/dto/request/RegistroProduccionRequestDto.java) · [Esquema](../../data/src/main/resources/db/migration/V1__esquema_inicial.sql#L161)
- `0` representa una cantidad declarada de cero. Un campo `null` de un registro histórico indica que ese dato se desconoce. Al consultar el histórico, se debe conservar esa distinción.

## Casos de aceptación del contrato

| `total` | `aceptadas` | `rechazadas` | `pendientes` | Resultado |
| ---: | ---: | ---: | ---: | --- |
| 100 | 92 | 3 | 5 | Válido. Las categorías suman el total. |
| 10.50 | 8.25 | 1.25 | 1.00 | Válido para un producto cuya unidad admite fracciones. |
| 10 | 10 | 0 | 0 | Válido. Las categorías sin unidades se declaran en cero. |
| 10 | 11 | -1 | 0 | Inválido. Hay una cantidad negativa aunque la suma coincida. |
| 10 | 7 | 1 | 1 | Inválido. Las categorías suman 9. |
| 10 | 9 | 1 | `null` | Incompleto como registro nuevo. En un registro histórico, la cantidad pendiente es desconocida. |

## Uso en el flujo de avance

- La #19 usa el contrato para capturar las cantidades y mostrar procesadas y aceptadas por separado. [Diseño del registro](https://github.com/Matiasnm14/optifactory/issues/19)
- Cada alta nueva requiere una `claveOperacion` UUID. El cliente genera una clave por avance y conserva esa misma clave si debe reintentar el envío. Un reintento del mismo usuario con la misma operación, turno y cantidades devuelve el registro original con el mismo identificador. Si se envía la línea, debe coincidir con la del avance original. Reutilizar la clave para otro envío devuelve `409`. Los avances históricos pueden carecer de clave.
- Cada avance nuevo requiere un producto con unidad definida y una operación de producto vinculada que pertenezca a la versión de la orden. Si falta esa relación o la unidad, la API devuelve `409` sin guardar. Los reintentos válidos de avances históricos devuelven el registro original.
- Una vez guardado un avance, la API protege la versión de la orden, el producto asociado a esa versión y su unidad. Los cambios a otros campos del catálogo siguen disponibles.
- Cuando existen avances en una operación de orden, la API conserva tanto su orden como la operación de producto vinculada.
- La #20 valida las cuatro cantidades al guardar un avance nuevo. Si falta una, es negativa o las categorías no suman el total declarado, la API devuelve `400` y el registro queda sin guardar. La igualdad se compara por valor decimal. [Validación](https://github.com/Matiasnm14/optifactory/issues/20) · [Servicio de avance](../../core/src/main/java/edu/upb/optifacotry/service/RegistroProduccionService.java)
- La #21 calcula el avance vigente a partir del último reporte acumulado. [Acumulados](https://github.com/Matiasnm14/optifactory/issues/21)

## Acumulado por orden

Cada reporte acumulado requiere una operación de consolidación vinculada a la versión de la orden y un producto con unidad definida. Desde el primer reporte quedan protegidos la unidad, el producto de la versión y la referencia de catálogo de la operación.

Un supervisor del área designa la operación que reporta el resultado global con `PUT /api/v1/ordenes-produccion/{id}/operacion-consolidacion` y el cuerpo `{"operacionOrdenId":"<uuid>"}`. La operación debe pertenecer a esa orden. Antes del primer reporte, el supervisor puede retirar la designación con `{"operacionOrdenId":null}` en el mismo `PUT`. Después del primer reporte, la operación queda fija.

Un operario del área guarda reportes con `POST /api/v1/ordenes-produccion/{id}/avance/reportes`. Cada reporte declara los totales acumulados de toda la orden, incluidos los descartes definitivos de etapas anteriores. Un parcial de 40 procesadas seguido por un final de 100 deja un acumulado de 100. El operario puede guardar directamente un final si completa la producción en una sola ocasión. Los avances por etapa y los históricos conservan sus propios registros.

El cliente envía `revisionAnterior` (0 para el primer reporte), `claveOperacion` (un UUID por envío), `turnoId`, `procesadas`, `aceptadas`, `rechazadas`, `pendientes`, `resultadoFinal` y `descripcion`. La descripción es obligatoria y aporta contexto al desglose numérico. El servidor registra la revisión, la operación, la línea, el responsable y la fecha. Una revisión desactualizada devuelve `409`. Un reintento equivalente conserva la revisión y devuelve el reporte ya guardado.

Para un reporte nuevo, el cliente copia `ultimaCorreccionId` de la consulta de avance a `ultimaCorreccionIdEsperada` del envío. Cuando la consulta devuelve `null`, se puede omitir el campo o enviar `null`. Si cambió la corrección desde la consulta, el alta devuelve `409` y el operario debe recargar el acumulado. Un reintento equivalente de un reporte ya guardado conserva la respuesta original aunque haya una corrección posterior.

Los reportes parciales pueden incluir unidades pendientes. Las procesadas y rechazadas de un reporte nuevo deben ser mayores o iguales a las del acumulado vigente, con su última corrección aplicada. Reclasificar un descarte definitivo requiere una corrección con historial. [Corrección de avances #114](https://github.com/Matiasnm14/optifactory/issues/114)

El resultado final solo se confirma en `EN_PRODUCCION` o `FINALIZADA` y con cero unidades pendientes. La confirmación conserva el histórico y bloquea nuevos reportes globales y nuevos avances por operación de toda la orden. Los reintentos válidos de registros existentes conservan su respuesta original. Una orden `FINALIZADA` admite únicamente el reporte final. Las órdenes `CERRADA` y `CANCELADA` rechazan altas nuevas. Los reintentos válidos devuelven el reporte original aunque cambie el estado. La restricción de los reportes parciales antes del inicio y durante la pausa corresponde a la #142. Confirmar el resultado final y cerrar la orden son acciones independientes. [Inicio, pausa y reanudación #142](https://github.com/Matiasnm14/optifactory/issues/142)

`GET /api/v1/ordenes-produccion/{id}/avance` devuelve el objetivo, la revisión del último reporte y sus cantidades vigentes a Operación y Supervisión de Producción del área. Si ese reporte tiene una corrección, se usan las cuatro cantidades de su corrección más reciente y se devuelve su `ultimaCorreccionId`. El estado de confirmación y la revisión pertenecen al reporte original. Las aceptadas faltantes se calculan como el objetivo menos las aceptadas vigentes, con mínimo cero. Si la orden histórica no tiene objetivo, ese valor se devuelve vacío. `GET /api/v1/ordenes-produccion/{id}/avance/reportes` devuelve el historial paginado con las cifras que se guardaron originalmente.

| Estado | Resultado |
| --- | --- |
| `SIN_OPERACION` | Falta designar el origen. Las cantidades se devuelven vacías. |
| `SIN_REPORTES` | La operación ya está designada. Todavía no hay un acumulado declarado. |
| `PARCIAL` | Muestra las cantidades vigentes del último reporte parcial. |
| `CONFIRMADO` | Muestra las cantidades vigentes del reporte global final. |
