# HU-23: pérdida y recuperación de conexión

Implementación de [HU-23 #111](https://github.com/Matiasnm14/optifactory/issues/111) para `sebas-sst`. Cubre el umbral [#112](https://github.com/Matiasnm14/optifactory/issues/112), la última comunicación válida [#113](https://github.com/Matiasnm14/optifactory/issues/113), la presentación y los eventos [#115](https://github.com/Matiasnm14/optifactory/issues/115), y la prueba de desconexión y reconexión [#118](https://github.com/Matiasnm14/optifactory/issues/118).

## Regla de comunicación

Cada fuente usa su `tiempo_maximo_silencio` de PostgreSQL cuando es positivo. Si no está definido o no es positivo, usa `optifactory.monitoreo.vigencia-segundos` (predeterminado: 300 segundos). Esta es la misma regla de umbral que aplica HU-01 a la comunicación de fuentes integradas. La fuente pasa a `NO_ACTUALIZADA` solo cuando la edad de `ultima_comunicacion_valida` **supera** el umbral. Antes del primer mensaje válido responde `SIN_DATOS`; no se inventa una pérdida.

El servidor fija `recibido_en` al procesar el mensaje. Solo un mensaje válido de HU-22 actualiza `ultima_comunicacion_valida`. Mensajes rechazados, fechas de origen antiguas y fallos de recepción no hacen que una fuente se recupere. La fecha de origen puede ser antigua y no afecta al reloj de comunicación: la última comunicación es la recepción válida.

Un detector revisa las fuentes cada 10 segundos (`optifactory.integracion.revision-ms`). Al detectar un silencio, guarda un evento `PERDIDA` en `eventos_conexion` y fija `fuentes_integracion.estado=NO_ACTUALIZADA`. Una recepción válida posterior guarda `RECUPERACION` y vuelve a `ACTUALIZADA`. Si el detector no llegó a ejecutarse durante la desconexión, la recepción reconstruye ambas transiciones a partir del umbral y de la hora de recepción. El evento de pérdida lleva la hora en que se venció el umbral. Un bloqueo por fila impide duplicados si coinciden varias revisiones o recepciones.

Ni la pérdida ni la recuperación crean una avería, una parada, un estado `DETENIDA` o un nuevo estado de línea o máquina. La recuperación tampoco vuelve vigente un estado operativo antiguo. La máquina y su último dato válido permanecen consultables.

La recepción toma el bloqueo de la fuente **antes** de fijar `recibido_en`, y lo conserva durante la validación, el guardado del mensaje y la actualización de comunicación. El detector también obtiene su hora de evaluación después de adquirir ese mismo bloqueo. Si el detector se adelanta al procesamiento de una recepción, la recuperación usa una hora posterior a la pérdida; no reutiliza una hora capturada antes de esperar por la fuente. Los mensajes inválidos se conservan como rechazados y no generan recuperación.

## Consulta y pantalla

```http
GET /api/v1/integracion/simulada/maquinas/{maquinaId}/conexion
```

La ruta requiere sesión, rol vigente `MANTENIMIENTO` o `RESPONSABLE_MANTENIMIENTO`, y acceso al área de la máquina. Devuelve `fuenteId`, `fuenteNombre`, `comunicacion` (`SIN_DATOS`, `ACTUALIZADA` o `NO_ACTUALIZADA`), `ultimaComunicacionValida`, `tiempoMaximoSilencioSegundos` y hasta 100 eventos ordenados del más reciente al más antiguo. El estado se calcula en cada consulta, por lo que se muestra vencido sin esperar al siguiente ciclo del detector. La ruta de último valor de HU-22 sigue devolviendo el dato válido más reciente.

La pantalla `/integracion/` presenta la vigencia, el último recibo y el historial de pérdida y recuperación junto al último valor válido. Cuando la conexión vence, advierte que el dato mostrado es el último conocido. HU-01 mantiene sus indicadores separados de estado operativo y comunicación.

## Verificación

`ComunicacionFuenteTests` comprueba `SIN_DATOS`, recepción válida, umbral específico de fuente, pérdida sin duplicados, rechazo sin recuperación, recuperación válida, conservación de estados operativos y acceso autorizado. El detector se ejecuta en la prueba para verificar la transición programada. Usa `OPTIFACTORY_HU23_TEST_DB_URL` para PostgreSQL local o Testcontainers si no se define.

La regresión de concurrencia pausa una recepción, deja que el detector registre la pérdida y luego reanuda el mensaje. Verifica que `RECUPERACION.ocurrido_en >= PERDIDA.ocurrido_en`, que la recuperación coincida con la recepción persistida y que aparezca primero en el historial. Esta prueba falla con la captura de hora anterior al bloqueo.

Para comprobar las regresiones relacionadas, ejecutar `ComunicacionFuenteTests`, `IntegracionSimuladaTests` y `MonitoreoLineaTests` sobre la misma base de pruebas. La pantalla de integración se sirve en `/integracion/`.
