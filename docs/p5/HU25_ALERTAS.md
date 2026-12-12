# HU-25 · Consultar y atender alertas

[Historia #140](https://github.com/Matiasnm14/optifactory/issues/140) · [Reglas #146](https://github.com/Matiasnm14/optifactory/issues/146) · [Bandeja #147](https://github.com/Matiasnm14/optifactory/issues/147) · [Reconocimiento y acciones #148](https://github.com/Matiasnm14/optifactory/issues/148) · [Cierre #149](https://github.com/Matiasnm14/optifactory/issues/149)

## Reglas y destinatarios

| Evento | Gravedad | Recurso y área | Roles destinatarios |
| --- | --- | --- | --- |
| `PARADA_MAQUINA` | Alta | Una alerta al registrar una nueva parada de una máquina adscrita a una línea con área. Usa la fecha de inicio de la parada. | `SUPERVISION_PRODUCCION` |
| `PERDIDA_CONEXION` | Media | Una alerta por máquina activa adscrita a una línea con área y vinculada a la fuente, al registrar una transición a pérdida. Usa la fecha del evento de conexión. | `SUPERVISION_PRODUCCION`, `MANTENIMIENTO`, `RESPONSABLE_MANTENIMIENTO` |

Los roles destinatarios vigentes pueden consultar y atender alertas de sus áreas asignadas. Se guarda el área, el nombre del recurso y el ID del evento al generar la alerta. La migración V25 conserva el historial si se elimina la máquina o su línea. La reanudación de una parada y la recuperación de conexión conservan la alerta para que el destinatario documente su atención. Los eventos sin área válida no generan alertas y las reglas se aplican a eventos nuevos.

## Atención

La bandeja está en `/alertas/`, disponible desde el monitoreo. El listado muestra origen, recurso, fecha, gravedad y estado. El detalle permite reconocer la alerta y, una vez reconocida, registrar acciones y cerrar con un resultado obligatorio. El historial conserva las acciones, el reconocimiento y el cierre con el usuario autenticado y la fecha que asigna el servidor.

La API usa el prefijo `/api/v1/alertas`. Las consultas de alerta fuera del alcance devuelven 404 y los listados se paginan dentro del alcance autorizado. Las escrituras requieren CSRF.

| Operación | Resultado |
| --- | --- |
| `GET /` y `GET /{id}` | Bandeja y detalle. |
| `POST /{id}/reconocer` | Cambia `ABIERTA` a `RECONOCIDA`. Un reintento conserva el primer reconocimiento. |
| `POST /{id}/acciones` | Añade una `descripcion` a una alerta reconocida sin cambiar su estado. |
| `GET /{id}/acciones` | Historial paginado, incluyendo el de una alerta cerrada. |
| `POST /{id}/cerrar` | Registra el `resultado` y cambia `RECONOCIDA` a `CERRADA`. Un reintento con el mismo resultado conserva el primer cierre. |

Las acciones requieren una descripción de hasta 2000 caracteres y el cierre acepta un resultado de hasta 2000 caracteres. Las transiciones conservan el historial y se serializan por alerta. Las escrituras CRUD genéricas permanecen denegadas.
