# HU-26 · Indicadores de operación

La consulta compara el objetivo de unidades aceptadas con la producción confirmada de la misma población de órdenes. El tiempo de paradas mide la duración acumulada de los registros atribuibles a una línea. [HU-26](https://github.com/Matiasnm14/optifactory/issues/155) · [Criterios de aceptación](https://github.com/Matiasnm14/optifactory/issues/155#issuecomment-6920333608)

## Período y ámbito

`GET /api/v1/indicadores-operacion?lineaId=<uuid>&desde=<instante>&hasta=<instante>` recibe instantes ISO 8601 y exige que `desde < hasta`. El intervalo solicitado es `[desde, hasta)`. El servidor toma una sola hora de consulta y devuelve `corte = min(hasta, horaConsulta)` y la `zonaHoraria` configurada para la planta. Los eventos, reportes y correcciones se leen con fecha estrictamente anterior al corte. Si el corte es anterior o igual a `desde`, las métricas devuelven `SIN_DATOS` con `PERIODO_SIN_OBSERVACION`. [Contrato de programación](../p1/CONTRATO_PROGRAMACION_ORDEN.md)

Supervisión de Producción y Auditoría pueden consultar las líneas de sus áreas asignadas. Una línea ajena o inexistente devuelve `404`, un rol ajeno devuelve `403` y un período inválido devuelve `400`. Las órdenes y los reportes se limitan al área de la línea consultada. Para las paradas se verifica el área de cada contexto registrado. [Matriz de permisos](MATRIZ_PERMISOS.md)

## Fórmulas y fuentes

| Métrica | Cálculo | Unidad y fuentes |
| --- | --- | --- |
| `produccion[].planificada` | Suma del objetivo verificable de cada orden cuyo plan vigente al corte asigna la línea solicitada y cuyo fin cae en `[desde, hasta)`. | Unidad del producto. `eventos_orden`, `ordenes_produccion`, `versiones_producto`, `productos`, `reportes_avance_orden` y `registros_produccion`. |
| `produccion[].real` | Suma de unidades aceptadas verificadas del último reporte global final al corte para esa misma población. | Unidad del producto. `eventos_orden`, `reportes_avance_orden`, `correcciones_produccion`. |
| `produccion[].cumplimiento` | `100 × real / plan`, redondeado a dos decimales, con cobertura completa de ambas cifras y plan positivo. | Porcentaje. Producción planificada y real de la misma agrupación. |
| `paradas.total` y `paradas.porCausa[].duracion` | Suma de `min(fin, corte) − max(inicio, desde)` para las paradas que se solapan con el período observado. Para una parada abierta, el corte marca el fin del tramo observado. | Segundos, con fracciones cuando constan. `paradas` y, para la clasificación, `historial_causas_parada`. |

Se elige primero el último `PROGRAMACION_CONFIRMADA` u `ORDEN_REPROGRAMADA` de cada orden por fecha y UUID, y luego se aplican la línea y la fecha de fin. Una reprogramación desplaza la orden fuera del grupo anterior. En un período en curso el plan incluye los fines futuros dentro del intervalo solicitado que ya estaban programados al corte. La línea actual y las fechas editables pueden señalar un caso histórico incompleto. Para atribuir unidades al plan se necesita el evento con línea, turno, inicio y fin verificables.

La comparación se agrupa por producto y unidad. Para el período en curso se usa el objetivo vigente de la misma lectura. En un corte histórico se exige evidencia de que el objetivo ya estaba fijado, como un inicio o reporte global antes del corte. Un reporte global o un avance por operación de ese producto anterior al corte permite verificar la unidad histórica, porque el catálogo protege la unidad desde el primer avance. Los avances por operación sirven como evidencia de la unidad del plan. El cálculo de producción real usa los reportes globales finales. La versión aporta la relación con el producto. Si hay órdenes con producto sin verificar, se muestra el subtotal identificable con cobertura parcial para los grupos que podrían verse afectados. [Contrato de cantidades](../p1/CONTRATO_CANTIDADES_PRODUCCION.md)

Entre los reportes anteriores al corte gana la revisión más alta. Sobre esa revisión se usa la última corrección numerada anterior al corte, con las aceptadas de `valores_nuevos`. Un reporte parcial se cuenta como parcial y queda fuera de la suma. Un reporte emitido desde otra línea de la misma área permanece en la población de su orden y se cuenta en `reportesConLineaDistinta`. Una cancelación acreditada antes del corte retira la orden de ambas sumas. Si para una consulta histórica solo figura la cancelación en el estado actual, esa orden afecta la cobertura de ambas métricas. [Contrato de correcciones](../p1/CONTRATO_CORRECCIONES_PRODUCCION.md) · [Transiciones de órdenes](../p1/CONTRATO_TRANSICIONES_CIERRE_ORDEN.md)

La línea registrada en la parada determina su atribución histórica. Las reprogramaciones de la orden y los traslados posteriores de la máquina conservan esa atribución. Si la parada carece de línea registrada, la línea actual de su máquina u orden permite señalar un registro de atribución incierta. Para una parada con línea registrada, el indicador comprueba el área de esa línea y, cuando hay una orden asociada, el área de la orden. Para las paradas sin línea registrada, se comprueba también el alcance de los contextos actuales. Al crear una parada o cambiar su máquina o línea, la API exige que la línea indicada coincida con la asignación de la máquina cuando ambas constan. Una discrepancia devuelve `400`. Al registrar una parada sin `lineaId`, la API guarda la línea asignada a la máquina si consta. Al editar una parada con la misma máquina, omitir `lineaId` conserva su atribución. El cambio de área de una línea con historial de paradas devuelve `409`, incluso si todavía carece de órdenes o avances. Las paradas simultáneas aportan por separado. Los intervalos que solo tocan un límite quedan fuera del solapamiento. Una parada con inicio igual al fin dentro del período es evidencia de cero segundos. Para la causa se usa el último cambio anterior al corte. Cuando el primer cambio está en el corte o después, se usa la causa anterior de ese cambio. Una causa pendiente o de fecha incierta queda en `SIN_CLASIFICAR`, con `causaId: null`. La duración total se evalúa independientemente de la clasificación. Los intervalos y la línea registrada se leen de los datos guardados al consultar.

## Respuesta y cobertura

La raíz contiene `lineaId`, `desde`, `hasta`, `corte` y `zonaHoraria`, compartidos por todas las métricas. `produccion` contiene una entrada por grupo y `paradas` contiene `total`, `porCausa` y los conteos. Cada medida incluye `definicion`, `unidad`, `fuentes`, `valor`, `cobertura` y `motivos`.

- `COMPLETA` indica un resultado verificable, incluido cero.
- `PARCIAL` incluye el subtotal observado y las causas de la falta de cobertura.
- `SIN_DATOS` devuelve `null` cuando la fuente es insuficiente. El cumplimiento incluye `PLAN_CERO` cuando el plan completo vale cero y `POBLACION_INCOMPLETA` cuando falta cobertura en plan o real.

Los conteos de producción distinguen población, programación pendiente de verificar, planes verificados y reportes finales, parciales o ausentes. Los conteos de paradas distinguen registros, duraciones observadas, tramos abiertos, atribución incierta, intervalos inválidos y causas pendientes.

Este ejemplo muestra los campos del grupo para un plan de cero con un reporte final de cero unidades aceptadas. El porcentaje queda sin valor.

```json
{
  "productoId": "c1b6cd19-512a-47c1-8229-e951f9d4a92d",
  "unidad": "ud",
  "planificada": {
    "definicion": "Objetivo de unidades aceptadas de las órdenes planificadas al corte.",
    "unidad": "ud",
    "fuentes": ["eventos_orden", "ordenes_produccion", "versiones_producto", "productos", "reportes_avance_orden", "registros_produccion"],
    "valor": 0,
    "cobertura": "COMPLETA",
    "motivos": []
  },
  "real": {
    "definicion": "Unidades aceptadas del último reporte global final de esas órdenes al corte.",
    "unidad": "ud",
    "fuentes": ["eventos_orden", "reportes_avance_orden", "correcciones_produccion"],
    "valor": 0,
    "cobertura": "COMPLETA",
    "motivos": []
  },
  "cumplimiento": {
    "definicion": "Porcentaje de unidades aceptadas respecto al objetivo de la misma población.",
    "unidad": "%",
    "fuentes": ["produccion.planificada", "produccion.real"],
    "valor": null,
    "cobertura": "SIN_DATOS",
    "motivos": ["PLAN_CERO"]
  },
  "conteos": {
    "ordenes": 1,
    "programacionNoVerificable": 0,
    "planVerificado": 1,
    "reporteFinal": 1,
    "reporteParcial": 0,
    "reporteAusente": 0,
    "reportesConLineaDistinta": 0
  }
}
```

## Ejemplo para React

```jsx
export async function cargarIndicadores({ lineaId, desde, hasta }, signal) {
  const query = new URLSearchParams({ lineaId, desde, hasta });
  const respuesta = await fetch(`/api/v1/indicadores-operacion?${query}`, { signal });
  if (!respuesta.ok) throw new Error(`Indicadores (${respuesta.status})`);
  return respuesta.json();
}

export function ValorIndicador({ titulo, metrica }) {
  const estado = {
    COMPLETA: "Completa",
    PARCIAL: "Subtotal con cobertura parcial",
    SIN_DATOS: "Sin datos"
  }[metrica.cobertura];
  const numero = metrica.valor === null
    ? "Sin dato"
    : `${new Intl.NumberFormat("es-BO", { maximumFractionDigits: 9 }).format(metrica.valor)} ${metrica.unidad ?? ""}`;
  return (
    <section>
      <h3>{titulo}</h3>
      <p>{numero} · {estado}</p>
      {metrica.motivos.length > 0 && (
        <ul>{metrica.motivos.map(motivo => <li key={motivo}>{motivo.replaceAll("_", " ").toLowerCase()}</li>)}</ul>
      )}
      <p>{metrica.definicion}</p>
      <p>Fuentes {metrica.fuentes.join(", ")}</p>
    </section>
  );
}
```

La vista puede mostrar `desde`, `hasta` y `corte` con `Intl.DateTimeFormat` y `timeZone: zonaHoraria`. Reutiliza `ValorIndicador` para las medidas de producción y para cada duración por causa.
