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

- La cuenta debe estar activa y el equipo debe pertenecer a un área autorizada. La creación por el operario y la validación de la parada corresponden a [#33](https://github.com/Matiasnm14/optifactory/issues/33).
- Mantenimiento necesita una bandeja de solicitudes pendientes y el solicitante necesita consultar el estado de sus propias solicitudes. Los filtros, el acceso y la presentación se implementan en [#34](https://github.com/Matiasnm14/optifactory/issues/34).
- `PENDIENTE` es el estado inicial de la solicitud, distinto de los estados de una intervención. Esta definición no establece otras transiciones ni considera que crear una intervención cierre automáticamente la solicitud.
- La tabla `solicitudes_mantenimiento` y los DTO existentes contienen estos campos. El CRUD actual permite que el cliente envíe solicitante, fecha y estado y todavía no aplica este contrato. La protección y validación del alta corresponden a #33; la consulta por solicitante corresponde a #34.
