# HU-24 · Enviar una orden a una fuente simulada

[HU-24 #122](https://github.com/Matiasnm14/optifactory/issues/122) · [Formato #127](https://github.com/Matiasnm14/optifactory/issues/127) · [Escenarios #130](https://github.com/Matiasnm14/optifactory/issues/130) · [Envío #133](https://github.com/Matiasnm14/optifactory/issues/133) · [Espera #135](https://github.com/Matiasnm14/optifactory/issues/135)

En `/integracion/ordenes/`, selecciona una orden y una máquina, prepara el envío y elige una respuesta de prueba. Con el perfil `demo` se puede usar la orden `OP-SIM-DEMO` y la máquina `SIM-01`. La API exige el rol `SUPERVISION_PRODUCCION`, acceso a las áreas de la orden y la máquina y un token CSRF para las escrituras. La máquina debe pertenecer al área de la orden y a su línea cuando ya tiene una asignada.

Las rutas tienen el prefijo `/api/v1/integracion/simulada/ordenes`.

| Método y ruta | Comportamiento |
| --- | --- |
| `GET /maquinas` | Lista las máquinas activas con fuente simulada e identificador externo. |
| `POST /` | Prepara el envío con `ordenId` y `maquinaId`. Devuelve `201` y el recurso en `Location`. |
| `POST /{id}/enviar` | Transmite el envío preparado. Acepta `escenario` con `RECEPCION`, `RECHAZO` o `SIN_RESPUESTA`. El rechazo admite `motivo` opcional de hasta 500 caracteres. |
| `GET /{id}` | Devuelve el envío con su estado actual. |
| `GET /maquinas/{maquinaId}` | Lista los últimos 100 envíos visibles de la máquina. |

El servidor crea una correlación única por envío y guarda una copia de los datos transmitidos en `contenido`. Incluye `correlacion`, `ordenId`, `codigo`, `productoId`, `versionId`, `cantidadObjetivo`, `fechaObjetivo`, `fuenteId`, `maquinaId` e `identificadorExterno`. Una confirmación guarda la misma correlación, el resultado y el motivo cuando corresponde en `respuesta`. Repetir la transmisión del mismo ID devuelve el resultado existente.

| Estado | Significado |
| --- | --- |
| `PENDIENTE_DE_ENVIO` | El envío existe y está preparado para transmitir. |
| `ENVIADA` | Se transmitió en `enviadoEn` y sigue esperando una confirmación. |
| `RECIBIDA` | La fuente confirmó la recepción. El inicio de ejecución pertenece al flujo de producción. |
| `RECHAZADA` | La fuente rechazó el envío, con `motivo` si está disponible. |
| `SIN_CONFIRMACION` | La consulta se hizo a partir de `venceEn` y sigue sin respuesta. El plazo predeterminado es de 30 segundos desde el envío y se puede ajustar con `optifactory.integracion.ordenes.espera-segundos`. |

El escenario sin respuesta conserva la transmisión y su vencimiento en PostgreSQL. La consulta calcula el estado con ese plazo, incluso si la aplicación se reinicia. La simulación guarda sus resultados en `envios_ordenes`. Las órdenes de producción, la telemetría y el seguimiento de conexión conservan sus flujos propios.
