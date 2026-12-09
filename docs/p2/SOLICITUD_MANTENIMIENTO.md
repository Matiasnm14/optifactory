# Datos de una solicitud de mantenimiento

Contrato de la issue [#32](https://github.com/Matiasnm14/optifactory/issues/32), para que un operario reporte una anomalía y mantenimiento pueda darle seguimiento.

| Dato | Campo del modelo | Definición |
| --- | --- | --- |
| Identificador | `id` | UUID generado por el servidor; identifica la solicitud durante todo su ciclo de vida. |
| Equipo | `maquinaId` | Identificador obligatorio de la máquina a la que corresponde la anomalía. |
| Descripción | `descripcion` | Texto obligatorio, no vacío, que explica la anomalía observada. |
| Solicitante | `solicitanteId` | Usuario activo asociado a la identidad autenticada. Lo determina el servidor. |
| Fecha | `creadaEn` | Instante de creación en UTC, generado por el servidor. |
| Estado | `estado` | Situación de la solicitud. El alta comienza en `PENDIENTE`; el servidor controla el estado. |
| Parada relacionada | `paradaId` | Referencia opcional a una parada existente de la misma máquina; su asociación se desarrolla en #33. |

La referencia a una máquina no implica que se haya creado una parada ni una intervención. La fecha de creación de la solicitud es independiente del inicio de una parada.

## Alcance y seguimiento

- La cuenta debe estar activa y el equipo debe pertenecer a un área autorizada. La creación por el operario y la validación de la parada se implementan en [#33](https://github.com/Matiasnm14/optifactory/issues/33).
- La página `/solicitudes-mantenimiento.html` muestra la bandeja de pendientes de mantenimiento y los reportes propios del solicitante. Las consultas paginadas `GET /api/v1/solicitudes-mantenimiento/pendientes` y `GET /api/v1/solicitudes-mantenimiento/mias` aplican el alcance de área antes de paginar y contar. La primera requiere `MANTENIMIENTO` o `RESPONSABLE_MANTENIMIENTO`; la segunda devuelve solo solicitudes propias para `OPERACION` o los roles de mantenimiento. El detalle permite al operario consultar exclusivamente sus propias solicitudes visibles.
- `PENDIENTE` es el estado inicial. Mantenimiento puede marcar una solicitud como `ATENDIDA` mediante `POST /api/v1/solicitudes-mantenimiento/{id}/atender`. La transición requiere rol y área, rechaza repeticiones y registra el estado anterior, el nuevo, el responsable y la fecha en auditoría dentro de la misma transacción. La creación de una intervención no cambia automáticamente la solicitud: atenderla es una decisión explícita.
- `POST /api/v1/solicitudes-mantenimiento` admite `maquinaId`, `descripcion` y `paradaId` opcional. El servidor determina `solicitanteId`, `creadaEn` y el estado `PENDIENTE`; cualquier valor enviado por el cliente para estos campos se ignora. El alta requiere `OPERACION`, `MANTENIMIENTO` o `RESPONSABLE_MANTENIMIENTO` y comprueba las áreas de la máquina y la parada.
- El reporte original no admite edición ni borrado por los endpoints genéricos: su máquina, parada, descripción, solicitante y fecha se conservan. Los registros históricos con estados anteriores a este contrato no se modifican automáticamente.
- Las consultas propias conservan el filtro de las áreas actualmente autorizadas. Si se retira el acceso a un área, el usuario no ve reportes de esa área, aunque sea el autor; un cambio de política para conservar ese acceso debe acordarse con el equipo.
- Se permite asociar una parada antigua y vincular una misma parada a varias solicitudes: pueden ser reportes distintos. La parada debe existir y pertenecer a la misma máquina; no se infiere una ventana temporal ni unicidad que el modelo o la HU no definen.
