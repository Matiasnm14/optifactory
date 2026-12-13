# Planes de mantenimiento preventivo

La historia HU-10 programa mantenimiento preventivo en cuatro pasos: definir planes
([#45](https://github.com/Matiasnm14/optifactory/issues/45)), identificar revisiones pendientes
([#46](https://github.com/Matiasnm14/optifactory/issues/46)), registrar ventanas de indisponibilidad
([#47](https://github.com/Matiasnm14/optifactory/issues/47)) y registrar la revisión realizada
([#48](https://github.com/Matiasnm14/optifactory/issues/48)).

Los roles `MANTENIMIENTO` y `RESPONSABLE_MANTENIMIENTO` operan los planes y las revisiones dentro de
las áreas autorizadas de su usuario. La consulta de ventanas también está disponible para
`SUPERVISION_PRODUCCION`, que la usa al programar producción. Todas las respuestas respetan el área de
la línea de la máquina; una revisión con intervención también valida el área de la máquina de esa
intervención.

## Planes

`/api/v1/planes-preventivos` registra un plan para una máquina con sus actividades y una condición de
vencimiento:

- `FECHA`: requiere `fechaBase` y `frecuenciaTiempo`, un intervalo PostgreSQL positivo sin componentes
  negativos, como `1 month` o `30 days`. La fecha y hora base se expresan como un instante con zona
  horaria. No se envían datos de contador.
- `CONTADOR`: requiere el nombre de `contador`, una `frecuenciaUso` mayor que cero y una `lecturaBase`
  no negativa. La frecuencia y la lectura usan la misma unidad del contador. No se envían frecuencia de
  tiempo ni fecha base.

El tipo se normaliza a mayúsculas y los textos se guardan sin espacios exteriores. Si al crear no se
indica `activo`, se registra como `true`; si se omite al editar, se conserva su valor actual. La API
devuelve la frecuencia de tiempo en el formato normalizado por PostgreSQL y acepta ese valor al editar
el plan.

## Identificar revisiones pendientes

`POST /api/v1/revisiones-preventivas/evaluar` evalúa los planes activos visibles y genera las
revisiones cuyo vencimiento ya ocurrió. Acepta el parámetro opcional `maquinaId` para limitar la
evaluación a una máquina.

- Un plan por `FECHA` vence en cada instante `fechaBase + n * frecuenciaTiempo`. Se toma el último
  vencimiento que no supera el momento de la evaluación.
- Un plan por `CONTADOR` vence cuando la última lectura de ese contador alcanza
  `lecturaBase + n * frecuenciaUso`. Se toma el mayor umbral alcanzado.
- La clave de vencimiento es determinista (`FECHA:<instante>` o `CONTADOR:<umbral>`) y un índice único
  por plan, máquina y clave impide duplicar la revisión de un mismo vencimiento, aunque la evaluación se
  repita.
- Un plan mantiene como máximo una revisión abierta (`PENDIENTE` o `PROGRAMADA`) por máquina. Mientras
  exista, las evaluaciones siguientes no generan otra para esa máquina.
- Si el plan se reasigna a otro equipo, la evaluación considera la máquina actual: la nueva máquina
  puede generar su propia revisión aunque conserve la misma clave de vencimiento que una revisión de la
  máquina anterior. Cada máquina mantiene así su historial independiente.
- Si un plan por contador no tiene lecturas, la evaluación no inventa un vencimiento: lo informa en
  `noVerificables` con el contador y el motivo, porque no se pudo verificar la condición.

La respuesta incluye `generadas`, `existentes`, las `revisiones` creadas y los planes
`noVerificables`. Las revisiones se pueden consultar con
`GET /api/v1/revisiones-preventivas?estado=PENDIENTE&maquinaId=<uuid>`; el estado admitido es
`PENDIENTE`, `PROGRAMADA` o `COMPLETADA`.

## Registrar ventanas de mantenimiento

`PUT /api/v1/revisiones-preventivas/{id}/ventana` registra la indisponibilidad acordada para una
revisión no completada:

```json
{
  "inicioIndisponibilidad": "2026-12-15T08:00:00Z",
  "finIndisponibilidad": "2026-12-15T10:00:00Z"
}
```

El fin debe ser posterior al inicio. La revisión pasa a `PROGRAMADA`, queda con
`ventanaConfirmada=true` y conserva la ventana aunque después se complete. Una revisión completada no
admite una ventana nueva.

`GET /api/v1/revisiones-preventivas/ventanas?desde=<instante>&hasta=<instante>` devuelve las ventanas
confirmadas que se solapan con el rango solicitado. Es la consulta que producción usa para no programar
operaciones sobre una máquina indisponible. Las ventanas de revisiones completadas dejan de ofrecerse
para programación, pero permanecen en el histórico. El rango requiere `desde` y `hasta`, con `hasta`
posterior a `desde`.

Al registrar una ventana de una máquina activa, el servidor vuelve a consultar las órdenes vigentes de su línea. Si hay un solapamiento o una orden cuyo período impide descartarlo, responde `409` para coordinar antes de guardar. La confirmación de una orden y el registro de su ventana de mantenimiento comparten el bloqueo de la línea.

## Registrar una revisión realizada

`POST /api/v1/revisiones-preventivas/{id}/completar` registra el resultado de una revisión abierta:

```json
{
  "resultado": "Se cambió el aceite y se verificó el nivel",
  "intervencionId": null
}
```

El resultado es obligatorio. La revisión pasa a `COMPLETADA`, guarda `completadaEn` y el usuario
autenticado como `responsableId`. Si se informa `intervencionId`, la intervención debe existir y
pertenecer a la misma máquina del plan. Una revisión completada no se puede completar dos veces ni se
elimina: el histórico se conserva.

Las revisiones de una máquina se consultan con
`GET /api/v1/maquinas/{id}/antecedentes/revisiones-preventivas`. Cada revisión conserva la máquina con
la que se generó: si el plan se reasigna a otro equipo, las revisiones anteriores permanecen en el
historial de la máquina original. Un plan con revisiones registradas no se puede eliminar: la API
responde `409` para conservar el historial del equipo.

## Migración

La migración **V27** agrega la restricción de datos de los planes y las columnas
`maquina_id`, `vencimiento_en`, `lectura_objetivo`, `resultado`, `completada_en` y `responsable_id` de
las revisiones. Las revisiones históricas heredan la máquina de su plan para que el historial por
máquina no dependa de cambios posteriores del plan. También crea el índice único por
`(plan_id, maquina_id, clave_vencimiento)`, los índices de consulta de revisiones y ventanas, y las
restricciones de estado, ventana y resultado. Las restricciones se crean `NOT VALID` para conservar los registros
históricos sin alterarlos; un registro histórico que no cumpla el contrato debe corregirse antes de
volver a guardarlo.

El CRUD anterior permitía repetir la clave de vencimiento de un mismo plan. Antes de crear el índice
único, V27 conserva esos registros y marca los duplicados como `<clave>:DUPLICADO:<id>`, de modo que la
migración no falla ni elimina historial.

## Flujo de estados

```text
PENDIENTE --(ventana confirmada)--> PROGRAMADA --(resultado)--> COMPLETADA
     \-------------------------------------------------------/
                        (completar sin ventana)
```

Una revisión `PENDIENTE` ya representa un vencimiento real; la ventana solo acuerda cuándo se atenderá.
Completar directamente una revisión pendiente es válido cuando el mantenimiento se ejecutó sin una
ventana previa.
