# HU-22: recibir datos de una máquina simulada

Implementa [HU-22 #98](https://github.com/Matiasnm14/optifactory/issues/98) y sus subissues [#102](https://github.com/Matiasnm14/optifactory/issues/102), [#103](https://github.com/Matiasnm14/optifactory/issues/103), [#104](https://github.com/Matiasnm14/optifactory/issues/104) y [#106](https://github.com/Matiasnm14/optifactory/issues/106).

## Contrato

`POST /api/v1/integracion/simulada/mensajes` recibe `fuenteId`, `maquinaId`, `identificadorExterno`, `origenEn` opcional, `estado` opcional y `mediciones` opcional. La lista `mediciones` puede contener varias entradas `{variable, valor, unidad}`. Cada variable debe ser única y cada valor debe ser un número, booleano o texto. Debe haber al menos una medición o un estado. El estado admite `OPERANDO`, `DISPONIBLE` y `DETENIDA`. La fecha de origen no puede ser futura.

Por compatibilidad, se admite un solo `variable`, `valor` y `unidad` en la raíz del mensaje cuando no se envía `mediciones`. Mezclar los dos formatos o repetir una variable devuelve un mensaje inválido. `recibidoEn`, `valido` y `error` los establece el servidor.

Los ejemplos [válido](hu22/mensaje-valido.json) e [inválido](hu22/mensaje-invalido.json) usan los UUID de la demo local. En otro entorno deben sustituirse. La demo configura la máquina `SIM-01` y un usuario con rol de mantenimiento.

Una recepción válida devuelve `201`, registra el mensaje y crea una fila de `mediciones_maquina` por medición. Una recepción semánticamente inválida se registra con `valido=false`, devuelve `422` y no crea mediciones ni estado. JSON mal formado devuelve `400`. La ruta requiere sesión, rol de mantenimiento, área autorizada y CSRF.

Si el mensaje válido incluye `estado`, se registra en `historial_estados_operativos` para la máquina con referencia al mensaje. La ficha elige el último estado por fecha de origen, usando la de recepción cuando no exista origen; una recepción atrasada no reemplaza un estado más reciente. No modifica el estado de toda la línea: una máquina no representa por sí sola la agregación de su línea.

Las escrituras genéricas de `mensajes-recibidos` permanecen cerradas. La API genérica de `mediciones-maquina` sigue disponible para sus registros anteriores, pero rechaza crear, editar o borrar mediciones asociadas a mensajes de integración simulada. Así, el dato no puede contradecir el mensaje de origen ni puede añadirse una medición a un mensaje inválido.

## Consulta y vista

La vista `/integracion/` permite elegir máquinas activas de fuentes simuladas dentro de las áreas autorizadas, enviar varias mediciones en un mensaje y consultar resultados y errores.

```http
GET /api/v1/integracion/simulada/maquinas
GET /api/v1/integracion/simulada/maquinas/{maquinaId}/mensajes
GET /api/v1/integracion/simulada/maquinas/{maquinaId}/ultimo-valor?variable=temperatura
```

El historial muestra los últimos 100 mensajes, sus mediciones, estado, fechas, validez y motivo de error. `ultimo-valor` busca la variable dentro de la lista de mediciones de mensajes válidos y ordena por fecha de origen o recepción. Los mensajes anteriores con formato de una sola variable siguen siendo consultables. Una recepción inválida o tardía no sustituye un valor más reciente.

## Verificación

`IntegracionSimuladaTests` cubre varias mediciones en un mensaje, último valor por variable, estado de máquina, rechazo de escrituras genéricas, mensajes inválidos, permisos y CSRF. Se ejecuta con PostgreSQL de Testcontainers o `OPTIFACTORY_HU22_TEST_DB_URL`.
