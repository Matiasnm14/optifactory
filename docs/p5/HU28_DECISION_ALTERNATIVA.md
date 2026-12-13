# HU 28 · Registrar la decisión sobre una alternativa

[Historia #181](https://github.com/Matiasnm14/optifactory/issues/181) · [Permisos #182](https://github.com/Matiasnm14/optifactory/issues/182) · [Selección #184](https://github.com/Matiasnm14/optifactory/issues/184) · [Conservación #185](https://github.com/Matiasnm14/optifactory/issues/185) · [Aislamiento #187](https://github.com/Matiasnm14/optifactory/issues/187)

En **Comparar alternativas**, abre o guarda una evaluación, elige una de sus opciones, escribe la justificación y pulsa **Aprobar alternativa**. La comparación conserva todas las opciones, sus supuestos, recursos, restricciones y estimaciones. Tras aprobar se muestran la alternativa elegida, la justificación, la fecha y el responsable.

Solo puede aprobar una cuenta activa con rol vigente `SUPERVISION_PRODUCCION` y alcance sobre la orden y los recursos de la interrupción. Cualquier supervisor habilitado del ámbito puede decidir, incluido quien registró la evaluación. El servidor toma el responsable de la sesión y asigna la fecha. La justificación debe contener al menos un carácter visible y admite hasta 2000 caracteres.

| Ruta | Resultado |
| --- | --- |
| `POST /api/v1/evaluaciones-interrupcion/{id}/decision` | Aprueba una alternativa de esa evaluación con `alternativaId` y `justificacion`. Requiere CSRF. Devuelve la decisión persistida. |
| `GET /api/v1/evaluaciones-interrupcion/{id}/decision` | Devuelve `evaluacionId`, `ordenId`, `alternativaId`, `justificacion`, `aprobadoPor`, `nombreResponsable` cuando está disponible y `aprobadoEn`. Una evaluación visible sin datos de decisión devuelve 204. Una decisión histórica incompleta o inconsistente devuelve 409 con el motivo. |
| `GET /api/v1/evaluaciones-interrupcion/{id}/comparacion` | Conserva la fotografía de la HU 27 e incluye `decision` cuando existe. |

La evaluación admite una aprobación. Un reintento con la misma alternativa y justificación devuelve el registro original. Un cambio posterior devuelve 409. Las solicitudes concurrentes se serializan por evaluación. Una alternativa de otra evaluación o una evaluación fuera del alcance devuelve 404. Antes de aprobar, la API comprueba que la comparación guardada y los supuestos de todas sus alternativas se puedan recuperar. Si la comparación o el registro histórico están incompletos, la API devuelve 409 y conserva los datos existentes.

Al consultar otra interrupción, la pantalla cierra el formulario de aprobación anterior. Cada aprobación se realiza desde la comparación de la interrupción seleccionada.

La aprobación actualiza únicamente los campos de decisión de la evaluación existente. La programación, las órdenes, las reservas y las alternativas evaluadas se conservan. La aplicación de la decisión pertenece a la [HU 39](https://github.com/Matiasnm14/optifactory/issues/81).
