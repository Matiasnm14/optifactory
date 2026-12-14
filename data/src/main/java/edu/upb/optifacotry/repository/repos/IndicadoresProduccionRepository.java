package edu.upb.optifacotry.repository.repos;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class IndicadoresProduccionRepository {

    private static final String CONSULTA = """
            WITH ordenes_area AS (
                SELECT * FROM ordenes_produccion
                WHERE area_id = :area AND (creado_en IS NULL OR creado_en < :corte)
            ), eventos AS (
                SELECT h.orden_id, h.id, h.detalle, h.ocurrido_en, h.tipo,
                       h.tipo IN ('PROGRAMACION_CONFIRMADA', 'ORDEN_REPROGRAMADA') AS programacion,
                       (h.estado_nuevo = 'CANCELADA' OR h.tipo IN ('CANCELAR', 'ORDEN_CANCELADA', 'CANCELADA')) AS cancelacion
                FROM eventos_orden h JOIN ordenes_area o ON o.id = h.orden_id
            ), ultima_programacion AS (
                SELECT DISTINCT ON (orden_id) orden_id, id, detalle
                FROM eventos WHERE programacion AND ocurrido_en < :corte
                ORDER BY orden_id, ocurrido_en DESC, id DESC
            ), historial AS (
                SELECT orden_id,
                       bool_or(programacion AND ocurrido_en IS NULL) AS programacion_sin_fecha,
                       bool_or(tipo = 'PROGRAMACION_CONFIRMADA' AND ocurrido_en >= :corte) AS confirmacion_futura,
                       bool_or(tipo = 'INICIAR' AND ocurrido_en < :corte) AS inicio_confirmado,
                       min(ocurrido_en) FILTER (WHERE cancelacion) AS cancelada_en,
                       bool_or(programacion AND (ocurrido_en < :corte OR ocurrido_en IS NULL)
                           AND lower(detalle #>> '{nuevo,lineaId}') = :lineaTexto) AS menciona_linea
                FROM eventos GROUP BY orden_id
            )
            SELECT o.linea_id, o.fin_programado, o.estado, p.id AS producto_id, p.unidad,
                   CASE WHEN o.cantidad_objetivo >= 0 AND o.cantidad_objetivo < 'Infinity'::numeric
                        THEN o.cantidad_objetivo END AS objetivo,
                   e.id IS NOT NULL AS tiene_programacion, l.id AS linea_historica,
                   e.detalle #>> '{nuevo,turnoId}' AS turno_historico,
                   e.detalle #>> '{nuevo,inicioProgramado}' AS inicio_historico,
                   e.detalle #>> '{nuevo,finProgramado}' AS fin_historico,
                   h.programacion_sin_fecha, h.confirmacion_futura, h.inicio_confirmado, h.cancelada_en,
                   EXISTS (
                       SELECT 1 FROM operaciones_orden op
                       JOIN registros_produccion a ON a.operacion_orden_id = op.id
                       LEFT JOIN lineas la ON la.id = a.linea_id
                       WHERE op.orden_id = o.id AND a.registrado_en < :corte
                         AND (a.linea_id IS NULL OR la.area_id = :area)
                   ) AS avance_operacion,
                   CASE WHEN lr.id IS NOT NULL THEN r.linea_id END AS linea_reporte,
                   CASE WHEN lr.id IS NOT NULL THEN r.resultado_final END AS resultado_final,
                   CASE WHEN lr.id IS NULL THEN NULL
                        WHEN c.id IS NOT NULL THEN CASE WHEN jsonb_typeof(c.valores_nuevos -> 'aceptadas') = 'number'
                            THEN (c.valores_nuevos ->> 'aceptadas')::numeric END
                        WHEN r.aceptadas >= 0 AND r.aceptadas < 'Infinity'::numeric THEN r.aceptadas
                   END AS aceptadas
            FROM ordenes_area o
            LEFT JOIN versiones_producto v ON v.id = o.version_id
            LEFT JOIN productos p ON p.id = v.producto_id
            LEFT JOIN ultima_programacion e ON e.orden_id = o.id
            LEFT JOIN historial h ON h.orden_id = o.id
            LEFT JOIN lineas l ON l.area_id = o.area_id AND l.id::text = lower(e.detalle #>> '{nuevo,lineaId}')
            LEFT JOIN LATERAL (
                SELECT h.id, h.linea_id, h.resultado_final, h.aceptadas
                FROM reportes_avance_orden h WHERE h.orden_id = o.id AND h.registrado_en < :corte
                ORDER BY h.revision DESC, h.id DESC LIMIT 1
            ) r ON true
            LEFT JOIN lineas lr ON lr.id = r.linea_id AND lr.area_id = :area
            LEFT JOIN LATERAL (
                SELECT h.id, h.valores_nuevos FROM correcciones_produccion h
                WHERE h.reporte_id = r.id AND h.revision > 0 AND h.corregido_en < :corte
                ORDER BY h.revision DESC, h.id DESC LIMIT 1
            ) c ON lr.id IS NOT NULL
            WHERE (o.linea_id = :linea AND (o.estado IS DISTINCT FROM 'BORRADOR' OR o.fin_programado IS NOT NULL))
                OR l.id = :linea
                OR h.menciona_linea
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public IndicadoresProduccionRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Orden> consultar(UUID linea, UUID area, Instant corte) {
        // Las fechas persistidas tienen microsegundos. El límite superior exclusivo se redondea hacia arriba.
        Instant micros = corte.truncatedTo(ChronoUnit.MICROS);
        Instant limite = micros.equals(corte) ? corte : micros.plus(1, ChronoUnit.MICROS);
        return jdbc.query(CONSULTA, Map.of("linea", linea, "lineaTexto", linea.toString(), "area", area,
                "corte", limite.atOffset(ZoneOffset.UTC)), (rs, fila) -> new Orden(
                rs.getObject("linea_id", UUID.class), instante(rs, "fin_programado"), rs.getString("estado"),
                rs.getObject("producto_id", UUID.class), rs.getString("unidad"), rs.getBigDecimal("objetivo"),
                rs.getBoolean("tiene_programacion"), rs.getObject("linea_historica", UUID.class),
                rs.getString("turno_historico"), rs.getString("inicio_historico"), rs.getString("fin_historico"),
                rs.getBoolean("programacion_sin_fecha"), rs.getBoolean("confirmacion_futura"),
                rs.getBoolean("inicio_confirmado"), instante(rs, "cancelada_en"), rs.getBoolean("avance_operacion"),
                rs.getObject("linea_reporte", UUID.class), rs.getObject("resultado_final", Boolean.class),
                rs.getBigDecimal("aceptadas")));
    }

    private static Instant instante(ResultSet rs, String campo) throws SQLException {
        var valor = rs.getObject(campo, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }

    public record Orden(UUID lineaActual, Instant finActual, String estado, UUID productoId, String unidad,
                        BigDecimal objetivo, boolean tieneProgramacion, UUID lineaHistorica, String turnoHistorico,
                        String inicioHistorico, String finHistorico, boolean programacionSinFecha,
                        boolean confirmacionFutura, boolean inicioConfirmado, Instant canceladaEn, boolean avanceOperacion,
                        UUID lineaReporte,
                        Boolean resultadoFinal, BigDecimal aceptadas) {
    }
}
