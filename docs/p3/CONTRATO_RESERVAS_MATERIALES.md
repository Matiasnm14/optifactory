# HU-13 · Reservas de materiales por orden

En **Producción**, abrir la orden y consultar **Materiales de la orden** con el rol de supervisión de producción. Inventario también puede registrar y liberar reservas y consultar su historial desde **Inventario**. La API exige el área de la orden y respeta el área de origen del lote.

## Cantidades

`GET /api/v1/ordenes-produccion/{id}/materiales` agrupa por artículo las cantidades por unidad de las operaciones de la versión y las multiplica por la meta de la orden. Para una orden histórica sin versión usa las operaciones de producto vinculadas a la orden, sin repetirlas.

- **Reservada** suma las reservas vigentes de esa orden. Se excluyen las liberadas, canceladas y consumidas.
- **Cobertura por fecha** (`coberturaUtilizable`) descuenta de la cantidad registrada las reservas cuyos lotes vencen antes de `vigenciaRequerida`. Esas unidades figuran en `porLiberar`. Las reservas sin vencimiento mantienen su cobertura por fecha. Calidad y disponibilidad física siguen sujetas a sus validaciones propias.
- **Por reservar** indica la cantidad requerida menos la cobertura por fecha, con mínimo cero. Una reprogramación puede dejar unidades pendientes aunque la cantidad registrada alcance la meta.
- La reserva afectada sigue comprometiendo su lote hasta que se libera con motivo. Para evitar duplicar el compromiso, el alta solo admite la diferencia entre la meta y lo ya registrado. Al liberar, la vista actualiza los saldos y ofrece los lotes de reemplazo vigentes.
- **Disponible** usa el saldo para el uso RESERVA por lote y almacén, incluidas las restricciones de recepción, Calidad y los cruces confirmados. Cada opción es un máximo individual. La suma por almacén se limita al saldo global para descontar una sola vez las reservas sin lote.
- **Falta en stock** indica cuánto quedaría descubierto después de aplicar lo disponible a lo que falta reservar.
- Si la meta, la receta o la reserva vigente no permiten calcular lo pendiente, se muestra sin verificar y se impiden nuevas reservas de ese material. Los importes históricos no finitos conservan su representación en `cantidadNoFinita`.

## Operaciones

`POST /api/v1/reservas-materiales` recibe `ordenId`, `articuloId`, `almacenId`, `cantidad` y, cuando corresponde, `loteId`. Permite varias reservas parciales. La validación se repite con la orden y el artículo bloqueados. El servidor rechaza exceder el saldo o la necesidad pendiente. La reserva no mueve existencias físicas.

`POST /api/v1/reservas-materiales/{id}/liberacion` recibe `{"motivo":"Cambio de programa"}`. Libera la reserva completa una sola vez. El saldo se vuelve a calcular con las demás restricciones vigentes. El PUT anterior solo admite pasar a LIBERADA con motivo y sin cambiar referencias ni cantidad. No se permite borrar la reserva.

## Historial

`GET /api/v1/reservas-materiales?ordenId={id}` lista las reservas de la orden. `GET /api/v1/eventos-reserva?reservaId={id}&sort=ocurridoEn,desc` lista sus cambios. Cada alta o liberación guarda en la misma transacción un evento con cantidad, cuenta autenticada, fecha y motivo de liberación cuando corresponde. La reserva conserva la referencia a la orden y al artículo. Los eventos no se editan desde la API. No se reconstruyen actores ni fechas de altas históricas que carezcan de evento.

## Vigencia, incertidumbre y concurrencia

- El lote debe estar vigente hoy en la zona horaria de la planta y hasta el último día incluido en el intervalo programado. Si la producción termina a medianoche se considera el día anterior. El día de vencimiento sí se admite y un lote sin vencimiento no se excluye por fecha.
- La consulta y el alta utilizan el mismo conjunto de lotes elegibles. Las reservas sin lote se descuentan una vez del conjunto elegible por almacén. El saldo físico global sigue siendo un límite adicional.
- Un saldo no verificable devuelve nulos en `disponible` y `faltante`. Se conservan las opciones verificadas de los otros almacenes. Cuando se conoce que no hay unidades elegibles, la disponibilidad es cero.
- Tanto Reservas como Reposición bloquean primero la orden vinculada y después el artículo. Las altas y liberaciones de reservas vuelven a exigir INVENTARIO o SUPERVISION_PRODUCCION con los roles leídos tras bloquear la cuenta.
