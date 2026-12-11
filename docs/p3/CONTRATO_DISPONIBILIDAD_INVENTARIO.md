# Disponibilidad de inventario

La [#50](https://github.com/Matiasnm14/optifactory/issues/50) define cómo calcular el material disponible para una nueva reserva. El cálculo se hace por artículo, almacén y lote, en la unidad del artículo. Para artículos sin lote se usa su propio saldo sin lote.

- **Existentes:** saldo físico confirmado. Una reserva o un bloqueo por sí solo no cambia el saldo físico.
- **Reservadas:** cantidad vigente apartada y aún sin entregar. Si se entrega contra una reserva, disminuyen el saldo físico y la parte pendiente de la reserva por la misma cantidad. Una devolución repone existencias. Una reserva nueva requiere una decisión aparte.
- **Bloqueadas:** cantidad vigente restringida para el uso consultado. Una autorización de reproceso no libera material para nuevas reservas.
- **Reservadas y bloqueadas:** cantidad confirmada como presente en ambos grupos. Se conserva el vínculo con su reserva, pero esa parte queda impedida de usarse mientras siga bloqueada. Liberar solo una de las restricciones deja vigente la otra.

`disponibles = máximo(0, existentes − reservadas − bloqueadas + reservadasBloqueadas)`

Si la unión de reservas y bloqueos supera las existencias, se informa el déficit y queda cero disponible para nuevas reservas.

| Existentes | Reservadas | Bloqueadas | En ambos grupos | Disponibles | Déficit |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 30 | 20 | 0 | 50 | 0 |
| 100 | 30 | 20 | 10 | 60 | 0 |
| 100 | 30 | 20 | 20 | 70 | 0 |
| 15 | 10 | 10 | 0 | 0 | 5 |

Compartir el mismo lote no demuestra que las mismas unidades estén reservadas y bloqueadas. Cero significa que se confirmó que son grupos disjuntos. Si no se puede establecer el cruce, el saldo exacto se considera no verificado. Una reserva sin lote asignado se controla al nivel artículo y almacén y no se resta en cada lote. Al agregar saldos se usan grupos disjuntos y se conserva cualquier restricción pendiente de asignar.

El cálculo recibe los saldos vigentes y el cruce confirmado. La obtención de esos datos, sus estados y la aplicación de cambios de inventario se integran con las tareas de movimientos, reservas y calidad. La consulta y los filtros quedan en #51 y #52.
