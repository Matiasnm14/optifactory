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
- Mantenimiento necesita una bandeja de solicitudes pendientes y el solicitante necesita consultar el estado de sus propias solicitudes. Los filtros, el acceso y la presentación se implementan en [#34](https://github.com/Matiasnm14/optifactory/issues/34).
- `PENDIENTE` es el estado inicial de la solicitud, distinto de los estados de una intervención. Esta definición no establece otras transiciones ni considera que crear una intervención cierre automáticamente la solicitud.
- `POST /api/v1/solicitudes-mantenimiento` admite `maquinaId`, `descripcion` y `paradaId` opcional. El servidor determina `solicitanteId`, `creadaEn` y el estado `PENDIENTE`; cualquier valor enviado por el cliente para estos campos se ignora. El alta requiere `OPERACION`, `MANTENIMIENTO` o `RESPONSABLE_MANTENIMIENTO` y comprueba las áreas de la máquina y la parada.
- El `PUT` existente exige la representación completa y no permite cambiar solicitante, fecha o estado. La consulta por solicitante corresponde a #34.
