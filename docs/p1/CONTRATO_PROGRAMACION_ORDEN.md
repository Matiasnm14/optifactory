# Diseño de la programación de una orden

La #13 define cómo Supervisión de Producción elige una línea, un turno de inicio y un período para una orden de su área. [Tarea #13](https://github.com/Matiasnm14/optifactory/issues/13) · [HU-03](https://github.com/Matiasnm14/optifactory/issues/11)

## Selección

1. Consultar `GET /api/v1/ordenes-produccion/{id}` para mostrar la orden, su objetivo y la programación que tenga registrada.
2. Consultar `GET /api/v1/ordenes-produccion/{id}/lineas-compatibles` y ofrecer las líneas que tienen cobertura para toda la versión de la orden. Si la consulta indica que falta la versión, las operaciones o la cobertura, mostrar esa causa y dejar la selección pendiente. Una falla de la consulta se muestra como error de carga. [Contrato de compatibilidad](CONTRATO_COMPATIBILIDAD_LINEAS.md)
3. Consultar `GET /api/v1/turnos` y mostrar el horario de cada turno del catálogo. El supervisor elige el turno en el que empieza la orden y escribe la fecha y hora de inicio y fin. El fin puede quedar en un turno posterior.

### Prueba provisional de selección

Con la aplicación iniciada, abrí `/programacion-ordenes/index.html`. Supervisión puede validar línea, turno y período, revisar los conflictos y confirmar o reprogramar una orden. Las órdenes que ya no admiten programación siguen disponibles en modo de consulta con su historial, según el acceso del usuario.

Abrí [seleccion-programacion.http](seleccion-programacion.http) en IntelliJ con la API de desarrollo iniciada. Definí `OPTIFACTORY_HTTP_USUARIO` y `OPTIFACTORY_HTTP_CLAVE` como variables de entorno del proceso de IntelliJ. Usá una cuenta de Supervisión de Producción del área de la orden. La colección usa únicamente consultas `GET`.

Ejecutá las solicitudes en orden y copiá los identificadores elegidos en las variables del archivo. Después de elegir la línea, repetí la consulta de su página para verificarla contra la orden. La última solicitud comprueba que el fin sea posterior al inicio y que el inicio corresponda al turno, incluidos los turnos nocturnos. Si pasa, muestra el JSON con la selección. Los ejemplos usan segundos completos y el desfase de La Paz, `-04:00`.

En el selector definitivo, una orden sin líneas compatibles debe mostrar la causa informada por la API. Cambiar la orden invalida la línea elegida y cambiar el inicio obliga a volver a comprobar el turno. El guardado y su historial siguen el contrato de la #16.

## Período y turnos

- El período incluye el instante inicial y excluye el final. El fin debe ser estrictamente posterior al inicio. Dos períodos que se tocan en un extremo se consideran consecutivos.
- El inicio debe estar dentro del turno seleccionado en la zona horaria de planta. Si la hora final del turno es anterior a su hora inicial, el turno termina al día siguiente. En un turno de 22:00 a 06:00, un inicio a las 02:00 pertenece al turno que empezó la noche anterior.
- La interfaz presenta fechas y horas en la zona de planta que devuelve `GET /api/v1/ordenes-produccion/programacion/zona-horaria`. El backend resuelve las horas locales mediante `GET /api/v1/ordenes-produccion/programacion/periodo`, con los parámetros `inicio` y `fin`. Usa `optifactory.planta.zona-horaria` (por defecto `America/La_Paz`) y devuelve dos instantes UTC para las consultas y el guardado. Una hora inexistente o ambigua se rechaza para que se pueda elegir otra.
- Personal puede editar el horario de un turno si los inicios de sus órdenes programadas, en producción o pausadas siguen dentro del nuevo horario. Si el cambio deja alguno fuera o el inicio está sin verificar, debe resolverse esa programación antes de guardar el cambio de turno.
- La #14 revisa conflictos a lo largo de todo el período. La #15 revisa personal disponible durante las partes de los turnos que la orden ocupa e informa cuando falten datos. [Conflictos #14](https://github.com/Matiasnm14/optifactory/issues/14) · [Materiales y personal #15](https://github.com/Matiasnm14/optifactory/issues/15)

## Consulta de materiales y personal

`GET /api/v1/ordenes-produccion/{id}/disponibilidad-programacion` recibe `lineaId`, `inicioProgramado` y `finProgramado`. La consulta requiere `SUPERVISION_PRODUCCION` sobre el área de la orden y comprueba que la línea siga siendo compatible. Devuelve dos resultados independientes.

- **Materiales.** Multiplica las cantidades por unidad de las operaciones por el objetivo de la orden y suma por artículo. Muestra la cobertura de las reservas vigentes, el saldo utilizable y el faltante confirmado para el fin propuesto. El cálculo reutiliza las reglas de Inventario y Reservas, incluida la vigencia del lote y las restricciones de Calidad. Cuando faltan datos para verificar el saldo, la cifra queda vacía. Una receta incompleta permite consultar las necesidades conocidas, pero impide calificar toda la cobertura como `CUBIERTO`. Un faltante confirmado mantiene el estado `FALTANTE` aunque haya otros datos por verificar. Si falta un objetivo válido, la consulta sigue indicando qué recetas necesitan revisión y deja vacías las cantidades requeridas. [Consulta de inventario #51](https://github.com/Matiasnm14/optifactory/issues/51) · [Liberación de reservas #61](https://github.com/Matiasnm14/optifactory/issues/61)
- **Personal.** Evalúa dotación y capacitaciones requeridas por tramo del período. Usa la disponibilidad registrada, descuenta ausencias y compromisos con otra línea u orden y cuenta personas distintas. `CUBIERTO` indica que el mínimo se cumple con los datos confirmados. `FALTANTE` indica que ni siquiera las personas que podrían cubrir el tramo alcanzan el mínimo. `NO_VERIFICADO` indica que faltan horarios, requisitos o datos de capacitación para concluir. La respuesta entrega cantidades por tramo, sin exponer nombres, motivos de ausencia ni datos de otras asignaciones.

La consulta informa los hallazgos. La asignación de personas, las reservas de stock y la confirmación de la orden corresponden a sus respectivos flujos.

La cobertura de reservas y el saldo libre se calculan para el uso `CONSUMO_PRODUCCION`. Un bloqueo de ese uso reduce la cobertura de programación incluso cuando la cantidad todavía se puede reservar. El alta de reservas evalúa el uso `RESERVA`. Si el único inventario registrado y visible corresponde a lotes que vencen antes de la fecha requerida, el saldo utilizable es cero. La ausencia de registros de saldo se informa como `NO_VERIFICADO`.

Programación descuenta una sola vez el cruce confirmado entre reservas y bloqueos de un mismo lote y almacén. También reconoce el cruce cuando el saldo físico permite determinar una única cantidad coincidente. Si el cruce o su atribución a la orden sigue siendo incierto, las cantidades que dependen de ese dato quedan sin verificar.

Al validar la selección, la pantalla consulta disponibilidad y conflictos en paralelo. Muestra los materiales requeridos y las operaciones sin receta verificada. Para personal muestra la dotación mínima y los disponibles y faltantes confirmados por tramo, también para cada capacitación requerida. Un faltante desconocido queda sin cifra. Si falla una consulta, el resultado de la otra sigue visible. Al cambiar la selección, se descartan ambos resultados.

## Consulta de conflictos

`GET /api/v1/ordenes-produccion/{id}/conflictos-programacion` recibe la línea y el período propuestos. Requiere `SUPERVISION_PRODUCCION` sobre el área de la orden y verifica la compatibilidad de la línea.

- Compara las ventanas programadas de otras órdenes de la misma línea en `PROGRAMADA`, `EN_PRODUCCION` o `PAUSADA`. Las ventanas consecutivas pueden compartir su límite. Al reprogramar, la consulta excluye la propia orden.
- Devuelve los cruces conocidos paginados, con el código y el tramo exacto del solapamiento. Si hay una orden cuyo período incompleto o inválido impide descartar un cruce, muestra su presencia en `ordenesSinPeriodoVerificado`. El resultado de órdenes solo es `SIN_CONFLICTOS` si la consulta pudo descartar todos los cruces.
- La #14 cruza la propuesta con las ventanas confirmadas de máquinas activas de la línea. Las revisiones completadas conservan su historial y quedan fuera de la comprobación. La respuesta lista la máquina y el tramo exacto del cruce en `conflictosMantenimiento`. El estado es `CONFLICTOS` si hay un cruce, `NO_VERIFICADO` si solo hay ventanas confirmadas que impiden verificar el período por datos incompletos o inconsistentes, y `SIN_CONFLICTOS` si se pudo descartar el cruce. [Ventanas #47](https://github.com/Matiasnm14/optifactory/issues/47)
- `alternativasMantenimiento` muestra máquinas activas de esa línea que el catálogo vincula a la misma operación de la versión que una máquina afectada. La sugerencia exige que se pueda descartar un cruce de mantenimiento para todo el período en la máquina alternativa. Es informativa y el cruce de la línea sigue bloqueando la programación. [Compatibilidad de líneas](CONTRATO_COMPATIBILIDAD_LINEAS.md)

## Datos para confirmar

| Campo | Contenido |
| --- | --- |
| `lineaId` | UUID de una línea compatible del área de la orden. |
| `turnoId` | UUID del turno que contiene el inicio programado. |
| `inicioProgramado` | Fecha y hora de inicio con offset o en UTC. |
| `finProgramado` | Fecha y hora de fin con offset o en UTC. |

`PUT /api/v1/ordenes-produccion/{id}/programacion` recibe la selección. Requiere `SUPERVISION_PRODUCCION` del área y admite confirmar una orden en `BORRADOR` o reprogramar una orden en `PROGRAMADA`. Una reprogramación requiere `motivo` y el valor de `programadoEn` que el cliente leyó en la orden, enviado como `programadoEnEsperado`. En órdenes sin esa fecha el valor esperado es nulo. Si la programación cambió desde la lectura, se responde `409`. Repetir la misma programación ya registrada conserva el resultado y su evento original si pasan las comprobaciones vigentes.

La acción vuelve a verificar el período, el turno de inicio, que el producto de la versión siga activo, la compatibilidad de la línea y los cruces con órdenes y ventanas de mantenimiento. La confirmación exige `SIN_CONFLICTOS` en ambas comprobaciones. Un cruce conocido o una comprobación pendiente devuelve `409` y conserva la programación anterior.

La acción bloquea la orden y la línea elegida antes de comprobar cruces y guarda en la misma transacción el estado `PROGRAMADA`, la programación y el evento. El servidor obtiene el responsable y la fecha. El evento conserva el estado anterior y nuevo, el motivo y los valores anteriores y nuevos de línea, turno e intervalo. `GET /api/v1/ordenes-produccion/{id}/programacion/historial` devuelve los eventos paginados a Operación y Supervisión del área. Los campos de auditoría se gestionan en esta acción. El `PUT` general conserva la edición de datos de un borrador y protege la línea, el turno, el período y la versión de las órdenes programadas o en ejecución. [Confirmación e historial #16](https://github.com/Matiasnm14/optifactory/issues/16)

La pantalla muestra los faltantes confirmados y los datos sin verificar de materiales o personal como advertencias. Con estos hallazgos, la acción se muestra como **Confirmar con advertencias**. Si hay cruces o no se pudieron descartar, la confirmación queda bloqueada. Si el guardado devuelve `409`, el supervisor puede recargar la orden conservando su propuesta y volver a validarla.

Programación y Mantenimiento toman el mismo bloqueo de línea. Si se confirma primero una ventana, el guardado de la orden rechaza el cruce. Si se confirma primero la orden, la ventana se rechaza y hace falta coordinar la reprogramación de una de las dos. El guardado comprueba nuevamente el rol y el área después de adquirir los bloqueos.

La edición o eliminación de un recurso compatible comparte ese bloqueo con la programación. Si el cambio deja sin cobertura una orden vigente que la línea podía producir, se rechaza con `409`. Si hay otro recurso que cubre las operaciones afectadas, el cambio se puede guardar.

La desactivación de una máquina o línea también conserva la cobertura de las órdenes vigentes. Al trasladar una máquina activa, se bloquean las líneas de origen y destino en un orden común. Se verifica la cobertura del origen y el mantenimiento del destino antes de aceptar el cambio.

La confirmación también comparte el bloqueo de la versión con el catálogo. Si agregar, trasladar o quitar una operación de producto deja sin cobertura una orden vigente, el cambio devuelve `409`. Los cambios de nombre o secuencia de una operación conservan su flujo habitual.

La edición de una operación de producto y los cambios en sus recursos compatibles bloquean primero la operación. Si se reasigna un recurso a otra operación, se bloquean ambas operaciones en un orden estable antes de tomar los bloqueos de recursos, máquinas o líneas.

Al reprogramar, la vista conserva el instante original de cada extremo del período que el usuario deja intacto, incluidos sus microsegundos. Para validar el intervalo, el servidor recibe para cada extremo la hora local editada o el instante original.

Reactivar una máquina o mover una máquina activa toma ese bloqueo en la línea de destino. Si una ventana confirmada pendiente de la máquina cruza una orden vigente o impide confirmar que el período está libre, el cambio devuelve `409` y conserva la asignación y el estado de la máquina.

## Casos de aceptación

| Selección | Resultado esperado |
| --- | --- |
| Turno de mañana, orden de 06:00 a 14:00. | El período ocupa 8 horas de un turno. |
| Turno de mañana, orden de 06:00 a 18:00. | El período ocupa 12 horas. La mañana aporta 8 horas y la tarde 4. |
| Turno de noche, orden del 10 de diciembre a las 22:00 al 11 de diciembre a las 06:00. | El período ocupa un turno nocturno de 8 horas. |
| Turno de noche, inicio el 11 de diciembre a las 02:00. | El inicio corresponde a la noche del 10 de diciembre. |
| Turno de mañana, inicio a las 14:00. | La selección debe corregirse al turno que comienza a las 14:00. |
| Fin igual o anterior al inicio. | El período debe corregirse antes de confirmar. |
| Una línea pierde cobertura después de seleccionarla. | La verificación de la #16 debe rechazar la confirmación y permitir elegir otra línea. |
