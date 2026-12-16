package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.dto.response.HistorialOrdenEventoResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class HistorialOrdenRepository {
    private static final String HISTORIAL = """
            WITH historial AS (
                SELECT o.id, 'ORDEN' AS fuente, 'CREAR' AS tipo, o.creado_en AS ocurrido_en,
                       o.creado_por AS responsable_id, NULL::text AS estado_anterior,
                       NULL::text AS estado_nuevo, NULL::text AS motivo, NULL::jsonb AS detalle
                FROM ordenes_produccion o
                WHERE o.id = :orden AND (o.creado_en IS NOT NULL OR o.creado_por IS NOT NULL)
                UNION ALL
                SELECT e.id, 'EVENTO', e.tipo, e.ocurrido_en, e.responsable_id,
                       e.estado_anterior, e.estado_nuevo, e.motivo,
                       CASE WHEN e.tipo IN (:programacion) OR e.tipo IN (:terminales) THEN e.detalle
                            WHEN e.tipo = :justificar THEN jsonb_build_object(
                                'revision', e.detalle -> 'revision', 'cantidadObjetivo', e.detalle -> 'cantidadObjetivo',
                                'aceptadas', e.detalle -> 'aceptadas', 'diferenciaAceptadas', e.detalle -> 'diferenciaAceptadas')
                       END
                FROM eventos_orden e
                WHERE e.orden_id = :orden AND (e.tipo IN (:eventos) OR (:supervisor AND e.tipo = :justificar))
                UNION ALL
                SELECT r.id, 'REPORTE', CASE WHEN r.resultado_final THEN 'RESULTADO_FINAL' ELSE 'REPORTE_PARCIAL' END,
                       r.registrado_en, r.responsable_id, NULL, NULL, NULL,
                       jsonb_build_object('revision', r.revision, 'descripcion', r.descripcion,
                           'procesadas', r.procesadas, 'aceptadas', r.aceptadas,
                           'rechazadas', r.rechazadas, 'pendientes', r.pendientes)
                FROM reportes_avance_orden r WHERE r.orden_id = :orden
                UNION ALL
                SELECT c.id, 'CORRECCION', 'CORREGIR_RESULTADO', c.corregido_en, c.responsable_id,
                       NULL, NULL, c.motivo, jsonb_build_object('revisionReporte', r.revision,
                           'anterior', jsonb_build_object('procesadas', c.valores_anteriores -> 'procesadas',
                               'aceptadas', c.valores_anteriores -> 'aceptadas',
                               'rechazadas', c.valores_anteriores -> 'rechazadas',
                               'pendientes', c.valores_anteriores -> 'pendientes'),
                           'nuevo', jsonb_build_object('procesadas', c.valores_nuevos -> 'procesadas',
                               'aceptadas', c.valores_nuevos -> 'aceptadas',
                               'rechazadas', c.valores_nuevos -> 'rechazadas',
                               'pendientes', c.valores_nuevos -> 'pendientes'))
                FROM correcciones_produccion c JOIN reportes_avance_orden r ON r.id = c.reporte_id
                WHERE :supervisor AND r.orden_id = :orden
            )
            """;

    private static final String CONSULTA = HISTORIAL + """
            , pagina AS (
                SELECT * FROM historial ORDER BY ocurrido_en DESC NULLS LAST, fuente, id DESC
                LIMIT :limite OFFSET :offset
            )
            SELECT p.*, u.nombre AS responsable_nombre,
                   CASE WHEN p.tipo IN (:programacion) THEN jsonb_build_object(
                       'anterior', jsonb_build_object('linea', la.nombre, 'turno', ta.nombre,
                           'inicioProgramado', p.detalle #> '{anterior,inicioProgramado}',
                           'finProgramado', p.detalle #> '{anterior,finProgramado}'),
                       'nuevo', jsonb_build_object('linea', ln.nombre, 'turno', tn.nombre,
                           'inicioProgramado', p.detalle #> '{nuevo,inicioProgramado}',
                           'finProgramado', p.detalle #> '{nuevo,finProgramado}'))
                   ELSE p.detalle END AS resumen
            FROM pagina p
            LEFT JOIN usuarios u ON u.id = p.responsable_id
            LEFT JOIN lineas la ON la.area_id = :area AND la.id::text = lower(p.detalle #>> '{anterior,lineaId}')
            LEFT JOIN lineas ln ON ln.area_id = :area AND ln.id::text = lower(p.detalle #>> '{nuevo,lineaId}')
            LEFT JOIN turnos ta ON ta.id::text = lower(p.detalle #>> '{anterior,turnoId}')
            LEFT JOIN turnos tn ON tn.id::text = lower(p.detalle #>> '{nuevo,turnoId}')
            ORDER BY p.ocurrido_en DESC NULLS LAST, p.fuente, p.id DESC
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final JsonMapper json;

    public HistorialOrdenRepository(NamedParameterJdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public Page<HistorialOrdenEventoResponseDto> consultar(UUID orden, UUID area, List<String> programacion,
            List<String> eventos, String justificar, List<String> terminales, boolean supervisor, Pageable pagina) {
        var parametros = Map.of("orden", orden, "area", area, "programacion", programacion, "eventos", eventos,
                "justificar", justificar, "terminales", terminales, "supervisor", supervisor,
                "limite", pagina.getPageSize(), "offset", pagina.getOffset());
        var contenido = jdbc.query(CONSULTA, parametros, (rs, fila) -> {
            var fecha = rs.getObject("ocurrido_en", OffsetDateTime.class);
            var detalle = rs.getString("resumen");
            return new HistorialOrdenEventoResponseDto(rs.getObject("id", UUID.class), rs.getString("fuente"),
                    rs.getString("tipo"), fecha == null ? null : fecha.toInstant(), rs.getString("responsable_nombre"),
                    rs.getString("estado_anterior"), rs.getString("estado_nuevo"), rs.getString("motivo"),
                    detalle == null ? null : json.readTree(detalle));
        });
        long total = jdbc.queryForObject(HISTORIAL + "SELECT count(*) FROM historial", parametros, Long.class);
        return new PageImpl<>(contenido, pagina, total);
    }
}
