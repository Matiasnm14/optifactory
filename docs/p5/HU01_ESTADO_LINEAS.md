# HU-01: consultar el estado de las líneas

Implementación local de HU-01 para `sebas-sst`. Historia: [#1](https://github.com/Matiasnm14/optifactory/issues/1). Este documento describe el alcance, las reglas implementadas, la API, la pantalla, la base de datos y cómo comprobar la entrega. La guía paso a paso para instalar y arrancar está en el [README](../../README.md).

## Historia y alcance

**Como supervisor de producción**, quiero consultar el estado de las líneas, sus órdenes activas y la fecha y fuente de la última observación, para conocer la situación actual sin confundir información antigua o ausente con una parada.

HU-01 incluye las subtareas [#2 estados y reglas](https://github.com/Matiasnm14/optifactory/issues/2), [#3 vista general](https://github.com/Matiasnm14/optifactory/issues/3), [#4 filtros por área](https://github.com/Matiasnm14/optifactory/issues/4) y [#5 fuente y vigencia](https://github.com/Matiasnm14/optifactory/issues/5).

La consulta admite observaciones manuales y observaciones integradas ya guardadas en PostgreSQL. La simulación de una máquina y la recepción automática de mensajes corresponden a [HU-22](https://github.com/Matiasnm14/optifactory/issues/98); la detección e historial automáticos de pérdida y recuperación de comunicación corresponden a [HU-23](https://github.com/Matiasnm14/optifactory/issues/111). Esas funciones no se declaran implementadas por HU-01.

## Criterios de aceptación y trazabilidad

| Requisito | Implementación | Comprobación |
| --- | --- | --- |
| Consultar líneas con estado, orden activa, última actualización y fuente | API paginada y pantalla `/monitoreo/`; estado `SIN_DATOS` cuando no existe una observación válida | Abrir la pantalla y revisar las filas y el detalle |
| #2 Definir estados y reglas de actualización | Enum de estados para escrituras manuales, reglas de selección del último dato válido y restricción PostgreSQL V14 | Registrar los tres códigos permitidos; consultar observaciones antiguas, inválidas y fuera de orden |
| #3 Diseñar la vista general | Pantalla React con tabla, detalle, carga, error, lista vacía, actualización y registro manual | Iniciar sesión, abrir filas, recargar y usar el enlace del detalle |
| #4 Filtrar por área | `areaId` opcional; el filtro solicitado se intersecta con las áreas autorizadas antes de contar y paginar | Elegir áreas permitidas y comprobar que una selección sin resultados devuelve lista vacía |
| #5 Mostrar fuente y vigencia | Se muestran fuente, fecha de origen, recepción, vigencia y comunicación según el registro persistido | Comparar observación vigente, antigua, manual e integrada |
| Seguridad y alcance | Cuenta activa, rol vigente `SUPERVISION_PRODUCCION`, CSRF para escrituras y límite por áreas | Probar sesión ausente, rol/cuenta no habilitados y línea de otra área |

El 6 de diciembre de 2026 se volvió a cotejar este alcance con el texto y las relaciones de HU-01 (#1) y sus cuatro subissues (#2–#5) en GitHub. La HU-01 está asignada a `sebas-sst` y no declara bloqueos directos. La implementación local cubre las cuatro descripciones; que las subissues sigan abiertas en GitHub significa que todavía no están cerradas allí. La simulación/recepción automática queda fuera de HU-01 y pertenece a HU-22/HU-23.

## Estados y reglas de actualización — subtarea #2

| Código | Significado |
| --- | --- |
| `OPERANDO` | La última observación válida informa que la línea opera. |
| `DISPONIBLE` | La última observación válida informa que la línea está disponible, sin operar. |
| `DETENIDA` | La última observación válida informa una parada de la línea. |
| `SIN_DATOS` | Valor de consulta cuando no se encuentra una observación válida; no se guarda como estado operativo y no significa disponibilidad ni parada. |

Una nueva observación válida puede cambiar el estado entre cualquiera de los tres códigos operativos. Una orden activa, una máquina individual, la antigüedad del dato o la desconexión de una fuente no provocan por sí solas un cambio de estado.

La consulta selecciona el registro de `historial_estados_operativos` asociado explícitamente a la línea y descarta registros que no cumplen el contrato:

1. El estado debe ser uno de los códigos operativos reconocidos. La fecha de recepción no puede ser futura; si hay fecha de origen, tampoco puede ser futura.
2. La fuente debe ser `MANUAL` o `INTEGRADA`. Para `INTEGRADA`, el mensaje debe existir y ser válido, su fuente debe existir y la máquina debe pertenecer a la misma línea. Si el registro señala una máquina, debe coincidir con la del mensaje. Una máquina indicada en un registro manual también debe pertenecer a la línea.
3. Gana la fecha de origen más reciente; si falta, se usa la recepción. En empate se usan la recepción y el UUID para obtener un resultado estable. Una recepción retrasada no reemplaza una observación más reciente.
4. Consultar no cambia ni borra el historial. Un dato vencido conserva el estado, pero se presenta como `ULTIMO_ESTADO_CONOCIDO`.

Los códigos de estado para esta entrega se fijaron bajo la autorización de `sebas-sst`; no se afirma una aprobación formal del resto del equipo. Los productores de P2 y HU-22 deben escribir o normalizar estos códigos al integrarse. Para consolidar estados de varias máquinas en una línea, el productor debe definir explícitamente una regla de agregación; HU-01 no asume que una máquina representa toda la línea.

La migración V14 restringe nuevos registros de línea a los estados y fuentes admitidos, incluso si se insertan directamente en PostgreSQL. Se usa `NOT VALID` para no revalidar ni reescribir el historial legado al aplicar la migración; la lectura descarta registros antiguos que no cumplan las reglas. Las rutas genéricas de edición y eliminación de estados siguen denegadas. Una observación manual nueva agrega una fila y conserva las anteriores.

## Fuente, vigencia y comunicación — subtarea #5

`OPTIFACTORY_MONITOREO_VIGENCIA_SEGUNDOS` define el umbral general; su valor predeterminado es 300 segundos y debe ser positivo. Para una fuente integrada, un `tiempo_maximo_silencio` positivo reemplaza el umbral general. Si el intervalo de la fuente es nulo, cero o negativo, se usa el valor general.

- `tipoFuente`: `MANUAL` o `INTEGRADA` según el registro que respalda el estado.
- `ultimaActualizacion`: fecha de origen; si falta, fecha de recepción.
- `recibidoEn`: fecha en que la aplicación recibió el registro.
- `vigencia`: `SIN_DATOS`, `VIGENTE` o `ULTIMO_ESTADO_CONOCIDO`. Solo se considera vencido cuando la antigüedad **supera** el umbral.
- `comunicacion`: `SIN_DATOS` si no hay estado; `NO_APLICA` para estado manual; o `ACTUALIZADA`/`NO_ACTUALIZADA` para integrado. Se toma `ultima_comunicacion_valida` de la fuente y, si falta, la recepción del mensaje que respalda el estado.

La comunicación puede estar actualizada mientras el estado permanece antiguo. La recuperación de conexión no hace vigente automáticamente un estado operativo. HU-23 deberá generar los eventos de pérdida y recuperación; HU-01 solo presenta los campos disponibles en PostgreSQL.

## Órdenes activas

Se consideran activas `EN_PRODUCCION` y `PAUSADA`, de acuerdo con los conceptos usados en HU-34. Órdenes programadas, finalizadas, cerradas o canceladas no se muestran como activas. Si no hay órdenes activas, `ordenesActivas` es una lista vacía. Si hay varias, se devuelven todas y `conflictoOrdenesActivas` es `true`; no se escoge una arbitrariamente.

## API

Todas las rutas requieren autenticación y una cuenta activa con rol vigente `SUPERVISION_PRODUCCION` y acceso al área correspondiente.

```http
GET  /api/v1/lineas/estados?areaId=<uuid>&page=0&size=20
GET  /api/v1/lineas/{id}/estado
POST /api/v1/lineas/{id}/estado
```

El cuerpo del `POST` es `{"estado":"OPERANDO"}`; también acepta `DISPONIBLE` y `DETENIDA`. El cliente debe enviar token CSRF. El servidor fija responsable, fuente `MANUAL` y fechas; el cliente no puede suplantarlos.

| Respuesta | Uso |
| --- | --- |
| `200` | Consulta de detalle/lista, incluso si la lista está vacía |
| `201` | Observación manual guardada |
| `400` | UUID, ordenamiento o estado inválido; falta el estado |
| `401` | Petición API sin sesión autenticada |
| `403` | Cuenta/rol no habilitados o CSRF ausente/inválido |
| `404` | Línea inexistente o fuera de las áreas autorizadas |
| `409` | Línea inactiva para registrar observación |

Consultar un `areaId` ajeno produce una lista vacía para no revelar la existencia del área. Las líneas sin área asignada no son visibles para este alcance. El listado incluye líneas inactivas con `activo=false`, pero no permite escribir observaciones nuevas en ellas.

El listado responde con `content` y `page` (`size`, `number`, `totalElements`, `totalPages`). El orden predeterminado es `nombre,id`; se permiten `id`, `nombre` y `activo`. `areaId` filtra antes del conteo y paginado.

Ejemplo ilustrativo de elemento:

```json
{
  "id": "10000000-0000-0000-0000-000000000001",
  "areaId": "20000000-0000-0000-0000-000000000001",
  "nombre": "Envasado",
  "activo": true,
  "estado": "OPERANDO",
  "tipoFuente": "INTEGRADA",
  "fuenteId": "30000000-0000-0000-0000-000000000001",
  "fuenteNombre": "Fuente de ejemplo",
  "ultimaActualizacion": "2026-12-01T12:00:00Z",
  "recibidoEn": "2026-12-01T12:00:02Z",
  "vigencia": "ULTIMO_ESTADO_CONOCIDO",
  "ultimaComunicacionValida": "2026-12-01T12:00:02Z",
  "comunicacion": "NO_ACTUALIZADA",
  "ordenesActivas": [
    { "id": "40000000-0000-0000-0000-000000000001", "codigo": "OP-001", "estado": "EN_PRODUCCION" }
  ],
  "conflictoOrdenesActivas": false,
  "detalleUrl": "/api/v1/lineas/10000000-0000-0000-0000-000000000001/estado"
}
```

## Vista general — subtarea #3

La pantalla React se sirve desde la misma aplicación en `/monitoreo/`; no requiere otro servidor web ni CORS. Muestra nombre, estado, órdenes activas, fecha y fuente; ofrece filtro por área, ordenación por nombre A–Z/Z–A, paginación, detalle enlazable, registro manual y actualización manual o automática cada 30 segundos mientras la pestaña está visible.

La interfaz diferencia carga, error, lista sin resultados, `SIN_DATOS`, estado vigente y último estado conocido. `NO_ACTUALIZADA` se presenta como advertencia de comunicación, no como parada. Los contadores visibles corresponden a la página actual; el total corresponde al conjunto filtrado. El detalle se abre como diálogo accesible y se puede enlazar en la URL.

## Seguridad y consulta

El alcance del actor se aplica en el servidor antes de paginar; ocultar opciones en React no sustituye esta verificación. El registro manual exige el mismo permiso y área, CSRF y una línea activa. La identidad del responsable viene de la sesión autenticada.

La lectura del listado usa una transacción `REPEATABLE_READ`; consulta estados y órdenes por lotes para las líneas de la página. La migración V13 añade índices de consulta sin reescribir datos.

## Archivos principales

| Área | Ubicación |
| --- | --- |
| Controlador API | `optifacotry-api/src/main/java/edu/upb/optifacotry/controller/MonitoreoLineaController.java` |
| Consulta y vigencia | `core/src/main/java/edu/upb/optifacotry/service/MonitoreoLineaService.java` |
| Registro manual | `core/src/main/java/edu/upb/optifacotry/service/RegistroEstadoLineaService.java` |
| Consultas PostgreSQL | `data/src/main/java/edu/upb/optifacotry/repository/repos/EstadoOperativoRepository.java` |
| Restricciones e índices | `data/src/main/resources/db/migration/V13__consulta_estados_lineas.sql` y `V14__contrato_estados_lineas.sql` |
| Datos de demo | `optifacotry-api/src/main/resources/demo/monitoreo.sql` |
| Pantalla | `frontend/src/main.jsx` y `frontend/src/style.css` |

## Base de datos y ejecución local

La demo usa PostgreSQL local en `localhost:5432` y no necesita Docker Desktop. En Windows, `scripts/preparar-postgres-local.ps1` pide la contraseña del administrador `postgres`, crea el usuario de aplicación `optifactory_demo` y las bases de prueba. En Linux, `scripts/iniciar-demo-linux.sh` prepara la base demo mediante `sudo -u postgres`. Ninguno cambia el propietario de una base preexistente que pertenezca a otra cuenta.

Para pasos, requisitos, inicio de sesión y registro opcional del servidor en pgAdmin, sigue el [README del proyecto](../../README.md). El perfil `demo` solo escucha en `127.0.0.1`, usa credenciales de desarrollo y no debe activarse en producción.

## Verificación

La suite de pruebas usa PostgreSQL local y no requiere Docker. Ejecuta:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\scripts\verificar.ps1"
```

El script limpia y recrea los esquemas de `optifactory_test_api` y `optifactory_test_hu01`; no toca la base demo nueva `optifactory_demo_hu01_v13` ni las anteriores `optifactory_demo_hu01` y `optifactory_demo`. No guardes datos importantes en las bases de prueba.

El 6 de diciembre de 2026 se aplicaron los cambios locales de HU-01 sobre una copia temporal de `origin/main` (`48d8369`), sin modificar la rama de trabajo. `scripts/verificar.ps1` terminó con BUILD SUCCESS: 85 pruebas aprobadas, incluidas las 16 de HU-01; Flyway aplicó V1–V9 en las dos bases temporales PostgreSQL. La vista React también compiló. El script omite solo el reempaquetado Spring Boot para que se pueda verificar mientras la demo está usando el JAR. Las bases de demo no se limpian durante las pruebas.

En la carpeta de trabajo real, después de quitar únicamente las migraciones compiladas antiguas V6/V7, la verificación terminó con BUILD SUCCESS: 48 pruebas aprobadas, incluidas las 16 de HU-01. La vista React compiló y `mvnw package -DskipTests` generó el JAR con la pantalla y las migraciones V6–V9. El script de inicio omite `npm ci` cuando las dependencias ya están instaladas y son válidas, para que las ejecuciones repetidas funcionen también en una carpeta sincronizada por OneDrive.

La base local anterior `optifactory_demo` conserva V6/V7 preliminares de HU-01 con un contenido distinto al de `main`. Para preservar esos datos, la demo actual usa la base nueva `optifactory_demo_hu01`. Las instalaciones nuevas aplican V6/V7 del equipo y luego V8/V9 de HU-01.

## Dependencias de historias relacionadas

- HU-22 (#98) debe recibir los mensajes del simulador, validar su fuente y máquina, y conservar valores y fechas. HU-01 puede mostrar estados integrados solo si ya se guardaron correctamente.
- HU-23 (#111) debe registrar pérdida/recuperación y aplicar el umbral de silencio. HU-01 no inventa esos eventos ni convierte una desconexión en `DETENIDA`.
- El equipo de integración debe normalizar los estados al contrato de HU-01 y definir una regla explícita si varias máquinas determinan el estado de una línea.

HU-01 está publicada en el PR #209 como borrador. Los resultados anteriores corresponden a la verificación de la versión previa a esta integración.

Nota de integración (8 de diciembre de 2026): las migraciones propias de HU-01 se renumeraron a V11/V12 para seguir a #210 (V8/V9) y #211 (V10). Los resultados de verificación V1–V9 anteriores describen la ejecución histórica, antes de esta renumeración. Las bases locales que ya aplicaron V8/V9 de HU-01 requieren una base nueva para probar la secuencia integrada.

Actualización posterior: #211 ya está en main con V10. Como #210 se integrará antes de HU-01, se reservan V11/V12 para #210 y las migraciones de HU-01 pasan a V13/V14. La demo usa la base nueva optifactory_demo_hu01_v13 para conservar las bases que ya aplicaron numeraciones previas. La integración real con #210 debe repetirse cuando ese PR publique sus versiones finales.

Verificación de la nueva numeración: sobre main con #211, compilación limpia, 93 pruebas sin fallas (se excluyó la prueba de #211 que requiere Docker), Flyway aplicó V1–V7, V10, V13 y V14, y la demo cargó tres órdenes con area_id correcto. El JAR contiene static/monitoreo/index.html, app.js y app.css.
