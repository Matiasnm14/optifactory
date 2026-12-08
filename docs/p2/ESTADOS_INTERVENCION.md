# Estados de una intervención

La issue [#36](https://github.com/Matiasnm14/optifactory/issues/36) define el ciclo de seguimiento de la HU-08. Una intervención representa el trabajo de mantenimiento de un equipo. Su estado es independiente del estado operativo de la máquina y de la autorización de retorno al servicio.

## Estados

| Código | Significado |
| --- | --- |
| `PENDIENTE` | La intervención existe y aún no tiene técnico asignado. |
| `ASIGNADA` | Tiene técnico y está preparada para iniciar el trabajo. |
| `EN_CURSO` | El técnico está ejecutando el trabajo. |
| `EN_ESPERA` | El trabajo comenzó, pero está detenido temporalmente a la espera de poder continuar. |
| `COMPLETADA` | El trabajo tiene verificación y resultado registrados; no implica que la máquina esté autorizada para volver al servicio. |

El estado inicial es `PENDIENTE`. Cuando la creación y la asignación se realizan en la misma operación, se registra también la transición a `ASIGNADA`; no se omite el historial. El código de estado se almacena tal como figura en la tabla.

## Transiciones permitidas

| Desde | Hacia | Condición |
| --- | --- | --- |
| `PENDIENTE` | `ASIGNADA` | Se registran máquina, solicitud de origen, técnico, prioridad y fecha objetivo, según [#37](https://github.com/Matiasnm14/optifactory/issues/37). |
| `ASIGNADA` | `EN_CURSO` | Comienza el trabajo de mantenimiento. |
| `EN_CURSO` | `EN_ESPERA` | El trabajo se interrumpe temporalmente. |
| `EN_ESPERA` | `EN_CURSO` | Se reanuda el trabajo. |
| `EN_CURSO` | `COMPLETADA` | Se han registrado la verificación y el resultado, según [#39](https://github.com/Matiasnm14/optifactory/issues/39). |

Una transición al mismo estado o a otro estado no indicado se rechaza. `COMPLETADA` no tiene transiciones de salida definidas. Cancelación y reapertura no forman parte del ciclo establecido aquí; deben acordarse antes de introducirlas.

## Datos y trazabilidad

- La intervención conserva su máquina, solicitud, técnico, prioridad y fecha objetivo. El trabajo permite registrar diagnóstico, actividades y repuestos utilizados; estos últimos corresponden a [#38](https://github.com/Matiasnm14/optifactory/issues/38).
- En cada cambio se conservan intervención, estado anterior, estado nuevo, responsable y fecha. Para el registro inicial, el estado anterior es nulo y el nuevo es `PENDIENTE`. El responsable se deriva de la identidad autenticada y la fecha la establece el servidor.
- Los campos actuales `estado`, `diagnostico`, `actividades`, `resultado` y `verificacion` están en `intervenciones`; `historial_estados_intervencion` ya dispone de las columnas para estado anterior y nuevo, responsable y fecha. La causa de una espera no tiene columna específica; no se debe afirmar que queda guardada hasta acordar su almacenamiento.
- La actualización del estado y la escritura del historial deben hacerse en una transacción. Las reglas de rol y alcance deben respetar la [matriz de permisos](../p4/MATRIZ_PERMISOS.md): mantenimiento registra intervenciones dentro de sus áreas, y la liberación para retorno corresponde al responsable de mantenimiento según [#64](https://github.com/Matiasnm14/optifactory/issues/64).
- `COMPLETADA` no actualiza por sí sola la disponibilidad de la máquina ni autoriza su retorno. Las comprobaciones y la decisión de retorno se desarrollan en las issues #64, #65 y #66.

## Alcance de esta definición

El enum `EstadoIntervencion` contiene los códigos y transiciones permitidas para que las operaciones posteriores reutilicen el mismo contrato. El CRUD existente todavía acepta texto libre y no aplica estas reglas ni registra automáticamente el historial; su adaptación, las validaciones de los datos y las transacciones corresponden a las issues #37, #38 y #39. Antes de aplicar restricciones a registros existentes, se debe revisar cómo tratar valores históricos nulos o distintos a estos códigos.
