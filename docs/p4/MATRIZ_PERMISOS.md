# Matriz de roles y permisos de Optifactory

El equipo aprobó esta matriz de P4 para [#87](https://github.com/Matiasnm14/optifactory/issues/87). Cada permiso combina un recurso, una acción y un alcance.

| Recurso | Acción | Rol | Alcance |
| --- | --- | --- | --- |
| Cuentas, roles y asignaciones | Consultar cuentas y roles, asignar o retirar roles | `ADMIN` | Global |
| Historial de permisos | Consultar cambios | `ADMIN`, `AUDITORIA` | Global, solo lectura |
| Órdenes, turnos y avances | Consultar programación, registrar avances | `OPERACION` | Áreas asignadas |
| Órdenes y avances | Programar órdenes, consultar historial, autorizar correcciones | `SUPERVISION_PRODUCCION` | Áreas asignadas. Los campos corregibles se acuerdan en [#116](https://github.com/Matiasnm14/optifactory/issues/116). |
| Personal, disponibilidad y capacitaciones | Consultar y registrar personas, períodos y vigencias | `PERSONAL` | Áreas asignadas |
| Disponibilidad y capacitación | Consultar datos necesarios para asignar personal | `SUPERVISION_PRODUCCION` | Áreas asignadas |
| Controles, inspecciones y lotes no conformes | Mantener controles, registrar y evaluar inspecciones, bloquear lotes y registrar disposiciones | `CALIDAD` | Áreas asignadas. Los efectos de las disposiciones se acuerdan con Inventario en [#168](https://github.com/Matiasnm14/optifactory/issues/168). |
| Lotes y existencias | Consultar restricciones y registrar operaciones de inventario | `INVENTARIO` | Áreas asignadas |
| Equipos e intervenciones | Registrar intervenciones y comprobaciones | `MANTENIMIENTO` | Áreas asignadas |
| Equipos intervenidos | Verificar y liberar para el retorno a servicio | `RESPONSABLE_MANTENIMIENTO` | Áreas asignadas. Los responsables y las comprobaciones se acuerdan en [#64](https://github.com/Matiasnm14/optifactory/issues/64). |
| Reportes de seguridad | Registrar una condición insegura y aportar evidencia | Cuenta activa vinculada | Áreas asignadas |
| Reportes de seguridad | Consultar historial, asignar acciones, suspender y autorizar reanudaciones | `SEGURIDAD_INDUSTRIAL` | Áreas asignadas |
| Recursos, consumos y residuos | Mantener catálogos y registrar y consultar datos ambientales | `AMBIENTE` | Catálogos globales, registros de áreas asignadas |
| Indicadores de operación | Consultar valores y cobertura | `SUPERVISION_PRODUCCION`, `AUDITORIA` | Áreas asignadas |
| Alertas | Consultar, reconocer, registrar acciones y cerrar | Rol destinatario por evento | Áreas asignadas y destinatarios definidos en el [contrato de alertas](../p5/HU25_ALERTAS.md). |
| Alternativas de operación | Registrar una aprobación o rechazo | `SUPERVISION_PRODUCCION` | Para la aprobación de HU 28, las áreas de la orden y de la interrupción deben estar autorizadas. [Reglas de decisión](../p5/HU28_DECISION_ALTERNATIVA.md). |

Las issues [#88](https://github.com/Matiasnm14/optifactory/issues/88), [#89](https://github.com/Matiasnm14/optifactory/issues/89) y [#90](https://github.com/Matiasnm14/optifactory/issues/90) ya están cerradas. El backend resuelve la identidad autenticada en un `Usuario` activo mediante `referenciaAutenticacion` y lee de PostgreSQL los roles vigentes y las áreas asignadas. Las reglas filtran listados y totales y comprueban el alcance en las escrituras. La asignación o retiro de un rol exige el rol `ADMIN` vigente y genera auditoría. El administrador inicial se puede aprovisionar con `optifactory.security.bootstrap-admin`. [Servicio de permisos](../../core/src/main/java/edu/upb/optifacotry/service/PermisosService.java) · [Servicio de roles](../../core/src/main/java/edu/upb/optifacotry/service/UsuarioRolService.java)

La [#154](https://github.com/Matiasnm14/optifactory/issues/154) agregó un área explícita para personal. Al registrar una persona sin cuenta vinculada, se exige un área. Si hay una cuenta y se indica un área explícita, la cuenta debe tenerla asignada. El alcance se aplica también a los períodos y vigencias de capacitación de la persona. El registro de un reporte de seguridad conserva el requisito de una cuenta activa, una identidad inequívoca y el área asignada. [Servicio de personas](../../core/src/main/java/edu/upb/optifacotry/service/PersonaService.java) · [Servicio de reportes](../../core/src/main/java/edu/upb/optifacotry/service/ReporteSeguridadService.java)
