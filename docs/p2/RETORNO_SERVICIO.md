# HU-41 · Verificaciones y responsables del retorno a servicio

La [HU-41](https://github.com/Matiasnm14/optifactory/issues/63) busca que una persona autorizada decida si una máquina puede volver al servicio después de una intervención y que producción conozca su disponibilidad. Esta definición corresponde a la [#64](https://github.com/Matiasnm14/optifactory/issues/64), con base en los [criterios de aceptación de la historia](https://github.com/Matiasnm14/optifactory/issues/63#issuecomment-6919942726), los [estados de intervención](ESTADOS_INTERVENCION.md) y la [matriz de permisos](../p4/MATRIZ_PERMISOS.md).

## Alcance de una solicitud

La solicitud de retorno identifica una máquina y una intervención `COMPLETADA` vinculada a esa misma máquina. La intervención debe conservar el trabajo registrado, la verificación y el resultado exigidos por la HU-08. Completar la intervención demuestra que se registró el trabajo: no constituye una autorización de retorno ni modifica la disponibilidad por sí solo.

Cada solicitud se refiere a una intervención concreta; una intervención sin máquina, con estado histórico no reconocido o con datos incompletos requiere revisión antes de solicitar la liberación. Las comprobaciones y la decisión deben aplicarse dentro de todas las áreas relacionadas con la intervención y la máquina, incluidas las áreas de solicitud, parada, orden y técnico cuando existan.

## Verificaciones y condiciones

Para cada solicitud se registra al menos una verificación pertinente al trabajo realizado, con descripción y resultado explícito. Los resultados se distinguen como **conforme**, **no conforme** o **no aplica**; «no aplica» requiere una justificación. La persona que registra cada resultado y la fecha del servidor deben quedar identificadas. La verificación y el resultado ya guardados al completar la intervención son antecedentes: deben poder consultarse, pero no sustituyen automáticamente la revisión de retorno.

Se registran las condiciones pendientes que afecten el retorno o una declaración explícita de que no hay condiciones pendientes. Una comprobación no realizada o sin resultado no se considera conforme. Como decisión para esta historia, la aprobación requiere que todas las verificaciones estén conformes o justificadas como no aplicables y que no existan condiciones pendientes que impidan el retorno. Si una comprobación falla o hay una condición que impide el retorno, se registra el rechazo y su motivo; no se declara disponible la máquina.

El contenido de las pruebas depende de la máquina, la intervención y los procedimientos de la planta. Esta definición no inventa una lista universal de pruebas ni certifica que una prueba física se haya ejecutado. Antes de decidir, el responsable debe revisar las restricciones y suspensiones aplicables; una suspensión de seguridad vigente debe tratarse conforme a su propio proceso y no se levanta con la autorización de mantenimiento. La vinculación automática con otras restricciones y su alcance deben resolverse en la implementación, sin dar por verificadas condiciones que el sistema no pueda comprobar.

## Responsables y trazabilidad

| Acción | Responsable y alcance |
| --- | --- |
| Registrar verificaciones, resultados y condiciones | `MANTENIMIENTO` o `RESPONSABLE_MANTENIMIENTO`, con acceso a las áreas relacionadas. |
| Aprobar o rechazar el retorno | Usuario activo con rol vigente `RESPONSABLE_MANTENIMIENTO` y acceso a todas las áreas relacionadas. El servidor obtiene su identidad y la fecha de la decisión; no se aceptan como autoridad datos elegidos por el cliente. |
| Consultar disponibilidad | Producción dentro de sus áreas autorizadas; la forma de consulta y actualización se desarrolla en #67. |
| Levantar una suspensión de seguridad | `SEGURIDAD_INDUSTRIAL` mediante su flujo propio; la decisión de mantenimiento no reemplaza esa autorización. |

El responsable de la decisión puede ser quien registró una comprobación si tiene el rol y las áreas requeridos; no se presupone una aprobación por otra persona ni se permite delegar por texto libre. El rechazo requiere motivo no vacío y mantiene la máquina no disponible para el retorno. Tanto la aprobación como el rechazo conservan el autor, la fecha, las verificaciones, sus resultados y las condiciones consideradas. Una evaluación posterior debe conservar la decisión previa y sus antecedentes; no se debe sobrescribir ni borrar el historial.

## Relación con las siguientes issues

- [#65](https://github.com/Matiasnm14/optifactory/issues/65): registrar las comprobaciones, sus resultados y las condiciones pendientes con su identidad y fecha.
- [#66](https://github.com/Matiasnm14/optifactory/issues/66): aplicar estas reglas al aprobar o rechazar y conservar la decisión y el motivo del rechazo.
- [#67](https://github.com/Matiasnm14/optifactory/issues/67): actualizar y exponer la disponibilidad a producción y conservar sus cambios. La disponibilidad de servicio no debe confundirse con el campo de catálogo `activo` de la máquina ni con el estado operativo observado de la línea. Reanudar una parada o levantar una suspensión es una operación propia y no debe hacerse implícitamente.

## Estado actual de la aplicación

La definición #64 por sí sola no habilitaba operaciones de liberación. La entidad `retornos_servicio` contiene campos de intervención, verificaciones, resultados, condiciones, decisión, motivo, responsable y fecha, pero por sí sola no garantiza las reglas anteriores ni una auditoría por comprobación. El CRUD genérico de escritura de `RetornoServicioService` sigue denegado; las operaciones específicas se describen a continuación. Los registros históricos incompletos requieren revisión.

## Registro de evaluaciones (#65)

`POST /api/v1/retornos-servicio/evaluaciones` recibe `maquinaId`, `intervencionId`, la lista de `verificaciones` y `sinCondicionesPendientes`. Cada verificación contiene `descripcion`, `resultado` (`CONFORME`, `NO_CONFORME` o `NO_APLICA`) y, para `NO_APLICA`, una `justificacion` obligatoria. Si hay condiciones, `sinCondicionesPendientes` es falso y `condicionesPendientes` las describe; si no las hay, es verdadero y la descripción debe estar vacía. El servidor asigna identidad y fecha al registro y a cada comprobación, y guarda todo en una transacción. `GET /api/v1/retornos-servicio/evaluaciones/{id}` permite consultar la evaluación dentro del mismo alcance.

La migración V32 conserva los retornos anteriores sin inventar sus autores o comprobaciones. Las evaluaciones nuevas no registran una decisión ni reanudan paradas. Desde #67, una evaluación nueva registra la máquina como no disponible para el retorno mientras se resuelve. El CRUD genérico de escritura permanece denegado.

## Decisión de retorno (#66)

`POST /api/v1/retornos-servicio/evaluaciones/{id}/decision` recibe `decision` (`APROBADA` o `RECHAZADA`), `restriccionesRevisadas` y un `motivo` obligatorio para el rechazo. La decisión solo puede registrarla `RESPONSABLE_MANTENIMIENTO` dentro del alcance de áreas de la intervención. El servidor asigna responsable y fecha; los campos adicionales enviados por el cliente se rechazan. La evaluación, sus comprobaciones y la decisión pueden consultarse mediante el detalle de la #65.

Se decide únicamente sobre la última evaluación registrada para la intervención. La migración V32 incorpora un orden estable de registro para identificarla; las evaluaciones históricas sin los datos de registro no se consideran automáticamente aptas. La aprobación exige una intervención aún completada y vinculada a la misma máquina, al menos una comprobación, resultados conformes o justificados como no aplicables, ausencia de condiciones pendientes y confirmación expresa de que el responsable revisó las restricciones. Un reintento con la misma decisión, motivo y confirmación devuelve la decisión original; intentar modificarla produce un conflicto. Una nueva evaluación conserva las decisiones anteriores.

Antes de aprobar se verifica que no exista una suspensión de seguridad activa de la misma área, línea o de una operación de esa línea. Para no asumir que una operación suspendida es ajena a la máquina, el control trata cualquier suspensión de operación de la línea como restrictiva. Una suspensión con reanudación incompleta se trata como vigente. El alta de suspensiones y la aprobación se serializan por área para evitar aprobar simultáneamente con el registro de una suspensión. Las restricciones de otros sistemas o con alcance histórico incompleto requieren revisión por el responsable; la confirmación no implica que el sistema las haya validado automáticamente. La decisión no levanta suspensiones ni reanuda paradas.

La migración V33 protege los datos de las decisiones nuevas y conserva los registros históricos. La #67 registra la disponibilidad junto con la decisión y vuelve a evaluar las restricciones al consultarla; no cambia el campo de catálogo `activo` ni el estado operativo observado. Una decisión histórica no garantiza disponibilidad actual.

## Disponibilidad e historial (#67)

La migración V34 crea un historial propio de disponibilidad de retorno, sin convertir decisiones históricas en autorizaciones actuales. Registrar una evaluación añade un evento `EVALUACION_REGISTRADA` con estado `NO_DISPONIBLE`. Cada decisión guarda el evento `RETORNO_APROBADO` o `RETORNO_RECHAZADO` junto con el estado efectivo, su motivo, la máquina, la evaluación, el usuario y la fecha del servidor en la misma transacción. Si se aprueba mientras hay una parada activa, el historial conserva la aprobación con estado `NO_DISPONIBLE` y motivo `PARADA`. Una decisión posterior añade otro registro y conserva el anterior. Los reintentos idénticos no duplican eventos; un fallo al registrar el historial revierte la evaluación o decisión completa. El orden se conserva con una secuencia, incluso si dos fechas coinciden.

`GET /api/v1/maquinas/disponibilidad-retorno` muestra una página de máquinas de las áreas del usuario y el estado efectivo: `DISPONIBLE`, `NO_DISPONIBLE` o `SIN_REGISTRO`. Una máquina inactiva o con estado de catálogo desconocido, una intervención no completada, de estado desconocido, sin trabajo o sin evaluación registrada, una evaluación vigente sin aprobar, una parada activa o una suspensión de seguridad activa impiden mostrarla como disponible. Una parada o suspensión que finalizó después de la última aprobación, o un trabajo registrado desde entonces, exige una nueva evaluación y decisión: cerrar la restricción no restaura automáticamente la autorización anterior. Las suspensiones con reanudación incompleta se consideran vigentes. También se requiere revisar las intervenciones históricas sin trabajo o evaluación, porque no se dispone de datos suficientes para presumir que habilitan el retorno. El estado no verifica automáticamente restricciones de otros sistemas ni constituye una confirmación física de operación.

Producción, mantenimiento y responsables autorizados pueden consultar `GET /api/v1/maquinas/{id}/disponibilidad-retorno/historial`. Los eventos se filtran por todas las áreas de la intervención vinculada antes de paginar. El historial conserva las evaluaciones y decisiones registradas; paradas y suspensiones conservan sus propios historiales y se consultan para calcular el estado efectivo, sin inventar eventos retroactivos. El monitoreo de producción muestra el estado y permite consultar los eventos visibles.
