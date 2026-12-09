# HU-22: recibir datos de una máquina simulada

Implementación local de [HU-22 #98](https://github.com/Matiasnm14/optifactory/issues/98) para `sebas-sst`. Incluye el contrato [#102](https://github.com/Matiasnm14/optifactory/issues/102), los ejemplos [#103](https://github.com/Matiasnm14/optifactory/issues/103), la recepción y asociación [#104](https://github.com/Matiasnm14/optifactory/issues/104) y la presentación de resultados y errores [#106](https://github.com/Matiasnm14/optifactory/issues/106).

## Contrato de entrada

`POST /api/v1/integracion/simulada/mensajes` acepta JSON:

| Campo | Regla |
| --- | --- |
| `fuenteId` | UUID de una `fuentes_integracion` de tipo `SIMULADA` |
| `maquinaId` | UUID de una máquina activa, asociada a esa fuente y a una línea en un área autorizada |
| `identificadorExterno` | Identificador de la máquina en la fuente; debe coincidir con `maquinas.identificador_externo` |
| `variable` | Nombre de variable; puede omitirse solo si hay `estado` |
| `valor` | Número, booleano o texto cuando hay variable |
| `unidad` | Unidad opcional; por ejemplo `°C` o `rpm` |
| `estado` | Estado opcional de la máquina: `OPERANDO`, `DISPONIBLE` o `DETENIDA` |
| `origenEn` | Fecha UTC opcional emitida por la fuente; no puede ser futura |

El servidor fija `recibidoEn`, `valido` y `error`; esos campos no pueden ser suplantados. El `estado` de una sola máquina queda en el mensaje y **no** cambia automáticamente el estado de toda la línea, pues no existe aún una regla de agregación para varias máquinas.

## Mensajes de prueba

Los archivos [válido](hu22/mensaje-valido.json) e [inválido](hu22/mensaje-invalido.json) usan los UUID de la demo local; en otro entorno se deben sustituir. La demo asigna el identificador `SIM-01` a la máquina y el rol de mantenimiento al usuario de prueba. El segundo archivo usa un identificador externo incorrecto y debe devolver `422` con el motivo, dejando intacto el último valor válido.

```http
POST /api/v1/integracion/simulada/mensajes
Content-Type: application/json
X-XSRF-TOKEN: <token obtenido de /api/v1/csrf>
```

Una recepción válida devuelve `201`; una recepción semánticamente inválida se guarda con `valido=false`, sin crear medición y devuelve `422`. JSON mal formado devuelve `400` antes de poderse asociar a una fuente o máquina. La ruta requiere sesión, rol `MANTENIMIENTO` o `RESPONSABLE_MANTENIMIENTO`, área autorizada y CSRF. Las escrituras genéricas de `mensajes-recibidos` siguen cerradas.

## Consultas de resultados

La vista `/integracion/` permite elegir una máquina autorizada, enviar una observación y ver el historial y el último valor válido. Requiere una cuenta con rol de mantenimiento.

La lista `GET /api/v1/integracion/simulada/maquinas` incluye únicamente máquinas activas de fuentes simuladas, con identificador externo y dentro de las áreas autorizadas.

```http
GET /api/v1/integracion/simulada/maquinas/{maquinaId}/mensajes
GET /api/v1/integracion/simulada/maquinas/{maquinaId}/ultimo-valor?variable=temperatura
```

El historial muestra los 100 mensajes más recientes, con valor, unidad, estado, origen, recepción, validez y motivo de error. La consulta `ultimo-valor` solo considera mensajes válidos de la variable solicitada y ordena por fecha de origen, o de recepción cuando no existe origen. Una recepción tardía o inválida no sustituye un dato más reciente. Un mensaje con fuente o máquina inexistente se registra igualmente, aunque al no poder asociarse a una máquina existente solo se observa en la respuesta de recepción.

## Verificación

`IntegracionSimuladaTests` cubre recepción válida, mensaje inválido, recepción fuera de orden y controles de autenticación/CSRF. Se ejecuta con PostgreSQL de Testcontainers o `OPTIFACTORY_HU22_TEST_DB_URL`.

La integración se verificó sobre `main` en `388ab72` (PR #209 de HU-01 ya fusionado), conservando las migraciones V10–V14 y el SQL de demo con `area_id` en órdenes. En una base PostgreSQL 18 temporal y limpia pasaron 104 pruebas de API y servicios, incluidas 16 de HU-01 y 3 de HU-22. La clase `OrdenProduccionMigracionTests` requiere Docker y no formó parte de esa corrida. La vista estática pasó `node --check` y su ruta se comprobó con MockMvc.
