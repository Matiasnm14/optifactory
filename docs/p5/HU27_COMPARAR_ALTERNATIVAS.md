# HU 27 · Comparar alternativas ante una interrupción

La vista `/alternativas-operativas/index.html` está enlazada desde Monitoreo. Requiere supervisión de producción y una orden y una parada dentro de las áreas del usuario. La parada debe corresponder a la orden o a su línea cuando no declara una orden. Los traslados se comparan con otras líneas del área de la orden.

| Ruta, bajo `/api/v1/evaluaciones-interrupcion` | Resultado |
| --- | --- |
| `GET /contexto?ordenId=…&paradaId=…` | Orden y parada, máquina y línea afectadas, revisión de avance, cantidad pendiente de aceptar y plazo. |
| `POST /comparaciones` | Registra entre dos y diez escenarios con nombres distintos. Devuelve la comparación y su enlace. Requiere CSRF. |
| `GET /{id}/comparacion` | Recupera la fotografía guardada de la evaluación. |

Cada opción lleva `nombre`, `tipo` (`ESPERAR_REPARACION` o `TRASLADAR_PRODUCCION`), `supuestos` y, cuando se conoce, `disponibleDesde`. El traslado exige `lineaId`. La espera usa la línea afectada y respeta el fin real de la parada cuando existe. Si la parada sigue abierta, la hora de reanudación propuesta se considera un supuesto.

- **Pendiente.** Se lee `aceptadasFaltantes` del servicio de avance oficial. Así se mantiene la misma definición de objetivo menos unidades aceptadas de la orden vigente, incluida cualquier corrección que integre ese servicio. Sin un acumulado informado, la cantidad queda sin verificar.
- **Estimación.** La duración nominal es el pendiente multiplicado por el período de capacidad y dividido por la cantidad de capacidad de la línea, redondeada hacia arriba a segundos. Exige una unidad compatible, capacidad positiva y período fijo. El retraso se mide contra el fin programado o el fin del día objetivo en la zona configurable `optifactory.hu27.zona` (América/La_Paz por defecto). La duración modela producción continua hasta 90 días y no garantiza factibilidad.
- **Restricciones.** Para cada opción se comprueba cobertura de máquinas compatibles, paradas y ventanas preventivas confirmadas, solapes de programación, dotación y capacitación, y suspensiones de seguridad aplicables. Una suspensión de operación sigue a la actividad al evaluar un traslado. Las suspensiones de línea y área conservan su alcance. Si otra orden activa de la línea carece de un horario completo y válido, aparece `PROGRAMACION` en los datos no verificables, junto con la estimación nominal cuando se puede calcular. Se identifican controles obligatorios de calidad y se indica que su resultado requiere verificación en planta.
- **Materiales.** Se multiplican las cantidades de receta registradas por el pendiente. El saldo exacto se indica como `NO_VERIFICADO`. Una estimación conservadora de inventario no se usa como saldo exacto ni como garantía de cobertura.
- **Aislamiento.** Solo se escriben `evaluaciones_interrupcion` y `alternativas`, en una sola transacción. Se guarda la fotografía de contexto y los supuestos en el esquema existente. La comparación no aprueba alternativas ni modifica órdenes, existencias, reservas o programación.

[Historia y criterios #165](https://github.com/Matiasnm14/optifactory/issues/165) · [Contexto #167](https://github.com/Matiasnm14/optifactory/issues/167) · [Opciones #169](https://github.com/Matiasnm14/optifactory/issues/169) · [Restricciones #171](https://github.com/Matiasnm14/optifactory/issues/171) · [Estimaciones #175](https://github.com/Matiasnm14/optifactory/issues/175) · [Aislamiento #177](https://github.com/Matiasnm14/optifactory/issues/177)
