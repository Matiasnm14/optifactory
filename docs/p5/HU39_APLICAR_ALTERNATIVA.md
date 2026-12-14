# HU 39 · Aplicar una alternativa aprobada

[Historia #81](https://github.com/Matiasnm14/optifactory/issues/81) · [Decisión #82](https://github.com/Matiasnm14/optifactory/issues/82) · [Verificación #83](https://github.com/Matiasnm14/optifactory/issues/83) · [Vista previa #84](https://github.com/Matiasnm14/optifactory/issues/84) · [Aplicación #86](https://github.com/Matiasnm14/optifactory/issues/86)

En **Comparar alternativas**, abre la evaluación aprobada y elige **Verificar y ver cambios**. La vista muestra la programación actual y la propuesta, los cambios respecto del escenario aprobado, la cobertura de máquinas y las reservas de la orden que pueden respaldar el pendiente. Puedes indicar un nuevo inicio, respetando el escenario aprobado y el turno de la orden. Para una orden en ejecución, pausa primero mediante su flujo de ejecución.

| Ruta bajo `/api/v1/evaluaciones-interrupcion/{id}/aplicacion` | Resultado |
| --- | --- |
| `GET /previsualizacion` | Recalcula condiciones. Acepta `inicioSolicitado` como instante opcional. Devuelve una confirmación cuando la propuesta puede aplicarse. |
| `POST` | Requiere CSRF, la confirmación de la vista previa y el mismo `inicioSolicitado` si se indicó. Revalida y registra el resultado. Devuelve 409 con los cambios pendientes si dejaron de cumplirse las condiciones o cambió la propuesta. |
| `GET` | Consulta el último resultado registrado, con responsable y cambios. Devuelve 204 si todavía no hay aplicación. |

Solo Supervisión de Producción dentro del ámbito de la orden puede confirmar. Se conserva la aprobación original de la HU 28. La programación registra el nuevo período y la línea, el responsable y el identificador de aplicación en el historial de la orden. La orden pausada conserva ese estado y el turno se conserva.

Las reservas utilizables siguen asociadas a la misma orden. Para aplicar se requiere cobertura de materiales mediante reservas verificadas para consumo de producción. La aplicación registra los recursos verificados junto a la decisión. Los controles de calidad durante producción y la estimación de retraso se muestran como avisos. Una restricción operativa incumplida o indeterminada bloquea los cambios que requieren esa cobertura. Una suspensión de seguridad sigue vigente si falta la fecha o el responsable de reanudación. Para la vigencia del lote se usa el último instante incluido en la ventana programada.

La confirmación vuelve a leer los recursos antes de escribir. Durante esa verificación final y hasta guardar el resultado, PostgreSQL protege las lecturas de personal, paradas, disponibilidad de equipos, receta de materiales y lotes de las reservas, incluido su vencimiento. Si alguna de esas tablas tiene una escritura en curso, la confirmación devuelve 409 y es necesario renovar la vista previa. La programación, su historial y el registro de cambios se guardan en una sola transacción. Un reintento de una aplicación ya registrada devuelve el resultado original. En pantalla, ese resultado prevalece sobre cualquier vista previa que esté en curso. Si una confirmación queda pendiente, se registra el resultado sin cambios en la programación. Ante un error de almacenamiento, consulta el resultado antes de reintentar.
