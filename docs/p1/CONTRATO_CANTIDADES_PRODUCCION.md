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
- La #20 aplica las reglas al guardar, incluida la presencia de las cantidades y la igualdad de los decimales por valor. El servicio actual asigna los campos recibidos. La prueba que hoy envía solo `total` sirve para revisar la compatibilidad al activar estas reglas. [Validación](https://github.com/Matiasnm14/optifactory/issues/20) · [Servicio actual](../../core/src/main/java/edu/upb/optifacotry/service/RegistroProduccionService.java) · [Pruebas actuales](../../optifacotry-api/src/test/java/edu/upb/optifacotry/OptifacotryApplicationTests.java)
- La #21 define los acumulados de la orden y cómo evitar contar un registro repetido o las mismas unidades al pasar por varias operaciones. [Acumulados](https://github.com/Matiasnm14/optifactory/issues/21)
