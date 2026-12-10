# Compatibilidad entre productos y líneas

La #12 define cómo registrar y consultar qué líneas pueden ejecutar las operaciones de una versión del producto. La programación asigna una línea a la orden y comprueba que esa línea pueda cubrir todas las operaciones de su versión. [Tarea #12](https://github.com/Matiasnm14/optifactory/issues/12) · [HU-03](https://github.com/Matiasnm14/optifactory/issues/11)

## Configuración y cobertura

Supervisión de Producción configura los vínculos por operación mediante la API de `recursos-compatibles`. La consulta considera líneas explícitamente activas del área de la orden y aplica estas reglas para cada operación.

| Configuración del recurso | Cobertura |
| --- | --- |
| Línea sin máquina indicada | La línea registrada cubre la operación. |
| Máquina sin línea indicada en el recurso | La operación está cubierta en la línea actual de la máquina si la máquina está activa y pertenece a esa línea. |
| Línea y máquina indicadas en el recurso | La operación está cubierta si la máquina está activa y pertenece a la línea indicada. Una combinación inconsistente se conserva en el catálogo para revisión. |

Varias alternativas para una operación cuentan como una sola cobertura. Una operación de otra versión no aporta cobertura. La disponibilidad en un horario, los conflictos y los faltantes de materiales o personal se validan en las tareas de programación.

El catálogo exige que las líneas y máquinas estén activas explícitamente para crear o cambiar un vínculo de compatibilidad. Un recurso con actividad sin confirmar debe activarse antes de vincularlo. Al editar una línea o máquina, omitir `activo` conserva su estado. Los vínculos históricos se conservan y la consulta comprueba el estado vigente del recurso.

Mientras una versión esté vinculada a una orden u operación, el catálogo conserva el producto asociado y permite editar los demás datos de la versión.

## Consulta por orden

`GET /api/v1/ordenes-produccion/{id}/lineas-compatibles` devuelve la versión de la orden, las opciones paginadas y el estado de la verificación. Requiere `SUPERVISION_PRODUCCION` y acceso vigente al área de la orden.

| Estado | Significado |
| --- | --- |
| `SIN_VERSION` | La orden histórica no tiene una versión de producto asignada. |
| `SIN_OPERACIONES` | La versión todavía no tiene operaciones configuradas. |
| `SIN_COBERTURA_COMPLETA` | Ninguna línea activa del área tiene cobertura registrada para todas las operaciones. |
| `DISPONIBLE` | Hay líneas compatibles con todas las operaciones de la versión. |

La #13 podrá usar la consulta para presentar opciones. La #16 debe volver a comprobar la línea elegida al confirmar la programación para tener en cuenta posibles cambios en el catálogo. [Diseño de programación #13](https://github.com/Matiasnm14/optifactory/issues/13) · [Confirmación de programación #16](https://github.com/Matiasnm14/optifactory/issues/16)
