# Ficha de una máquina

Definición de los datos para la HU-06, issue #28, y de las consultas implementadas en las issues #29 y #30.

## Datos de la ficha

| Sección | Datos | Origen actual |
| --- | --- | --- |
| Identificación | `id`, `codigo`, `nombre`, `caracteristicas`, `identificadorExterno`, `fuenteId` | Máquina. El identificador externo y la fuente pueden faltar. |
| Ubicación | `ubicacion`, `lineaId`, nombre de línea y área de la línea | Máquina y su línea. La ubicación es el texto registrado en la máquina; no se sustituye por la ubicación de la línea. |
| Estado administrativo | `activo` | Máquina. `true` es activa, `false` desactivada y `null` estado no registrado. No representa el estado operativo. |
| Estado operativo | Estado, tipo de fuente y fechas de origen y recepción, cuando existan | Historial de estados operativos de la máquina. No inferir que está funcionando a partir de `activo`. La issue #2 define reglas para estados de líneas; debe aclararse cuáles aplican a máquinas. |
| Capacidades | Para cada recurso asociado a la máquina: `id`, `operacionId`, `lineaId`, cantidad, unidad y período en segundos | Recursos compatibles. Son capacidades por operación y recurso, no una única capacidad total de la máquina. La línea del recurso puede diferir de la línea asociada a la máquina. |
| Documentación | Para cada documento: `id`, `nombre`, `archivo` | Documentos de la máquina. `archivo` es el valor registrado; el modelo actual no garantiza que sea un enlace descargable. |

Los campos desconocidos se presentan como no registrados; una colección sin registros se presenta vacía. La ficha debe conservar la identificación y los datos disponibles de una máquina desactivada. Los datos de capacidades o documentos no deben suponerse existentes cuando no haya registros.

## Consulta implementada

La página `/maquinas.html` busca por código o nombre y abre la ficha de máquinas activas o desactivadas. `GET /api/v1/maquinas?buscar=...` devuelve los resultados paginados dentro del área autorizada; `GET /api/v1/maquinas/{id}/ficha` reúne la información de la máquina, la línea, los documentos y las capacidades visibles. Ambos requieren un rol de mantenimiento.

La ficha identifica el último estado operativo autorizado que tenga fecha de recepción, ordenado por esa fecha. Es un registro histórico y no afirma que el estado siga vigente. Las capacidades se devuelven solo cuando también se tiene un rol de consulta de recursos compatibles; `capacidadesAutorizadas` distingue una sección sin acceso de una lista sin registros. Los recursos se filtran por todas sus áreas relacionadas.

Los antecedentes se consultan en `GET /api/v1/maquinas/{id}/antecedentes/paradas` y `GET /api/v1/maquinas/{id}/antecedentes/intervenciones`. Ambos devuelven resultados paginados, también para máquinas desactivadas, y exigen un rol de mantenimiento y acceso al área de la máquina y de cada registro relacionado. Las intervenciones incluyen las asociadas directamente a la máquina y las vinculadas a través de una solicitud o de su parada.

## Acceso y alcance

La lectura actual de máquinas, documentos y estados operativos requiere el rol `MANTENIMIENTO` o `RESPONSABLE_MANTENIMIENTO` y se limita a las áreas autorizadas del usuario. Una máquina sin área accesible mediante su línea no es visible con la política actual. Una máquina fuera de alcance se trata como no encontrada.

La lectura actual de recursos compatibles requiere `OPERACION` o `SUPERVISION_PRODUCCION` y verifica tanto el área de la línea del recurso como la de la máquina. Al implementar la consulta de #29, se debe acordar la autorización para mostrar capacidades a mantenimiento y aplicar el alcance de cada recurso; no debe suponerse que el acceso a la máquina concede acceso a todos sus recursos compatibles. Si no hay autorización para una sección, se debe distinguir de una lista vacía.

## Criterios para la implementación posterior

- La ficha agrupa identificación, ubicación, estado, capacidades y documentación de la misma máquina, preservando los identificadores de sus relaciones.
- El estado administrativo y el operativo son independientes. La selección y vigencia del estado operativo requieren las reglas correspondientes; no se infiere un estado vigente sin ellas.
- Los permisos se comprueban en el servidor antes de devolver la ficha o sus secciones. No se amplía el acceso de los roles existentes por el solo hecho de definir esta ficha.
- La búsqueda y apertura de la ficha pertenecen a #29; la consulta de fallas e intervenciones pertenece a #30.
