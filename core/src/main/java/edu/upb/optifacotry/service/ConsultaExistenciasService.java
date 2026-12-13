package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.ExistenciaInventarioResponseDto;
import edu.upb.optifacotry.repository.dto.response.ExistenciaInventarioResponseDto.Alcance;
import edu.upb.optifacotry.repository.dto.response.ExistenciaInventarioResponseDto.Estado;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.UUID;

@Service
public class ConsultaExistenciasService {
    private static final String DATOS = """
            WITH %s movimientos AS (
                SELECT articulo_id, almacen_id, lote_id,
                    CASE WHEN bool_or(cantidad IS NULL OR cantidad <= 0 OR tipo IS NULL
                        OR cantidad = 'NaN'::numeric OR tipo NOT IN ('ENTRADA', 'SALIDA', 'DEVOLUCION')) THEN NULL
                    ELSE sum(CASE WHEN tipo = 'SALIDA' THEN -cantidad ELSE cantidad END) END AS cantidad
                FROM movimientos_inventario
                WHERE %s
                GROUP BY articulo_id, almacen_id, lote_id
            ), reservas AS (
                SELECT articulo_id, almacen_id, lote_id,
                    CASE WHEN bool_or(cantidad IS NULL OR cantidad < 0 OR cantidad = 'NaN'::numeric) THEN NULL ELSE sum(cantidad) END AS cantidad
                FROM reservas_materiales
                WHERE %s AND upper(btrim(coalesce(estado, ''))) NOT IN ('LIBERADA', 'CANCELADA', 'CONSUMIDA')
                GROUP BY articulo_id, almacen_id, lote_id
            ), bloqueos AS (
                SELECT l.articulo_id, b.almacen_id, b.lote_id,
                    CASE WHEN bool_or(b.cantidad IS NULL OR b.cantidad < 0 OR b.cantidad = 'NaN'::numeric) THEN NULL
                         ELSE sum(greatest(b.cantidad - coalesce(d.cantidad, 0), 0)) END AS cantidad
                FROM bloqueos_lote b
                JOIN lotes l ON l.id = b.lote_id
                LEFT JOIN LATERAL (
                    SELECT sum(cantidad) AS cantidad FROM disposiciones_lote
                    WHERE bloqueo_id = b.id AND upper(btrim(decision)) = 'LIBERACION' AND cantidad > 0
                ) d ON true
                WHERE %s
                GROUP BY l.articulo_id, b.almacen_id, b.lote_id
            ), saldos AS (
                SELECT articulo_id, almacen_id, lote_id FROM movimientos
                UNION SELECT articulo_id, almacen_id, lote_id FROM reservas
                UNION SELECT articulo_id, almacen_id, lote_id FROM bloqueos WHERE almacen_id IS NOT NULL
            ), cantidades AS (
                SELECT s.*,
                    CASE WHEN m.articulo_id IS NULL THEN 0 ELSE m.cantidad END AS existentes,
                    CASE WHEN r.articulo_id IS NULL THEN 0 ELSE r.cantidad END AS reservadas,
                    CASE WHEN b.lote_id IS NULL THEN 0 ELSE b.cantidad END AS bloqueadas,
                    CASE WHEN g.lote_id IS NULL THEN 0 ELSE g.cantidad END AS bloqueo_global
                FROM saldos s
                LEFT JOIN movimientos m ON m.articulo_id = s.articulo_id AND m.almacen_id = s.almacen_id
                    AND m.lote_id IS NOT DISTINCT FROM s.lote_id
                LEFT JOIN reservas r ON r.articulo_id = s.articulo_id AND r.almacen_id = s.almacen_id
                    AND r.lote_id IS NOT DISTINCT FROM s.lote_id
                LEFT JOIN bloqueos b ON b.articulo_id = s.articulo_id AND b.almacen_id = s.almacen_id AND b.lote_id = s.lote_id
                LEFT JOIN bloqueos g ON g.articulo_id = s.articulo_id AND g.almacen_id IS NULL AND g.lote_id = s.lote_id
                    AND m.cantidad > 0
            ), totales AS (
                SELECT articulo_id, almacen_id,
                    CASE WHEN count(existentes) = count(*) THEN sum(existentes) END AS existentes_global,
                    CASE WHEN count(reservadas) = count(*) THEN sum(reservadas) END AS reservadas_global,
                    bool_or(lote_id IS NULL AND reservadas > 0) AS reserva_sin_lote,
                    CASE WHEN count(bloqueadas + bloqueo_global) = count(*)
                         THEN sum(bloqueadas + bloqueo_global) END AS bloqueadas_global
                FROM cantidades
                GROUP BY articulo_id, almacen_id
            ), visibles AS (
                SELECT s.*, t.existentes_global, t.reservadas_global, t.bloqueadas_global, t.reserva_sin_lote,
                    a.codigo AS articulo_codigo, a.nombre AS articulo_nombre, a.unidad,
                    a.activo AS articulo_activo, al.activo AS almacen_activo,
                    a.requiere_lote, al.nombre AS almacen_nombre,
                    CASE WHEN l.articulo_id = a.id THEN l.codigo END AS lote_codigo,
                    (s.lote_id IS NULL OR l.articulo_id IS NOT DISTINCT FROM a.id) AS lote_valido
                FROM cantidades s
                JOIN totales t USING (articulo_id, almacen_id)
                JOIN articulos a ON a.id = s.articulo_id
                JOIN almacenes al ON al.id = s.almacen_id
                LEFT JOIN lotes l ON l.id = s.lote_id
                LEFT JOIN operaciones_orden op ON op.id = l.operacion_origen_id
                LEFT JOIN ordenes_produccion o ON o.id = op.orden_id
                WHERE (l.operacion_origen_id IS NULL OR o.area_id IN (:areas))
                  AND (cast(:loteId AS uuid) IS NULL OR s.lote_id = cast(:loteId AS uuid))
                  AND (NOT :ocultarEnCero OR (s.existentes, s.reservadas, s.bloqueadas, s.bloqueo_global)
                       IS DISTINCT FROM (0::numeric, 0::numeric, 0::numeric, 0::numeric))
            ), pagina AS (
                SELECT * FROM visibles
                ORDER BY articulo_codigo, almacen_nombre, lote_codigo NULLS FIRST,
                    articulo_id, almacen_id, lote_id NULLS FIRST
                LIMIT :limite OFFSET :offset
            )
            SELECT pagina.*, total.cantidad AS total
            FROM (SELECT count(*) AS cantidad FROM visibles) total
            LEFT JOIN pagina ON true
            ORDER BY articulo_codigo, almacen_nombre, lote_codigo NULLS FIRST,
                articulo_id, almacen_id, lote_id NULLS FIRST
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final PermisosService permisos;

    public ConsultaExistenciasService(NamedParameterJdbcTemplate jdbc, PermisosService permisos) {
        this.jdbc = jdbc;
        this.permisos = permisos;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<ExistenciaInventarioResponseDto> listar(UUID articuloId, UUID almacenId, UUID loteId,
                                                       boolean ocultarEnCero, Pageable pageable) {
        var areas = permisos.actorActual().areas();
        if (areas.isEmpty()) return Page.empty(pageable);

        var parametros = new MapSqlParameterSource("areas", areas)
                .addValue("articuloId", articuloId).addValue("almacenId", almacenId).addValue("loteId", loteId)
                .addValue("ocultarEnCero", ocultarEnCero)
                .addValue("limite", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        String articulo = articuloId == null ? "true" : "articulo_id = :articuloId";
        String almacen = almacenId == null ? "true" : "almacen_id = :almacenId";
        String filtro = articulo + " AND " + almacen;
        String filtroBloqueos = (articuloId == null ? "true" : "l.articulo_id = :articuloId")
                + (almacenId == null ? "" : " AND (b.almacen_id = :almacenId OR b.almacen_id IS NULL)");
        String claves = "";
        if (loteId != null) {
            // Se conservan las demás filas de estos almacenes para calcular el límite global.
            claves = """
                    claves AS (
                        SELECT articulo_id, almacen_id FROM movimientos_inventario WHERE lote_id = :loteId
                        UNION SELECT articulo_id, almacen_id FROM reservas_materiales WHERE lote_id = :loteId
                        UNION SELECT l.articulo_id, b.almacen_id FROM bloqueos_lote b
                              JOIN lotes l ON l.id = b.lote_id
                              WHERE b.lote_id = :loteId AND b.almacen_id IS NOT NULL
                    ),
                    """;
            filtro += " AND (articulo_id, almacen_id) IN (SELECT articulo_id, almacen_id FROM claves)";
            filtroBloqueos += " AND EXISTS (SELECT 1 FROM claves k WHERE k.articulo_id = l.articulo_id"
                    + " AND (b.almacen_id IS NULL OR k.almacen_id = b.almacen_id))";
        }
        return jdbc.query(DATOS.formatted(claves, filtro, filtro, filtroBloqueos), parametros, rs -> {
            if (!rs.next()) return Page.empty(pageable);
            long total = rs.getLong("total");
            var resultados = new ArrayList<ExistenciaInventarioResponseDto>();
            do {
                if (rs.getObject("articulo_id") != null) resultados.add(toResponse(rs));
            } while (rs.next());
            return new PageImpl<>(resultados, pageable, total);
        });
    }

    private static ExistenciaInventarioResponseDto toResponse(ResultSet rs) throws SQLException {
        UUID lote = rs.getObject("lote_id", UUID.class);
        boolean requiereLote = rs.getBoolean("requiere_lote");
        BigDecimal existentes = rs.getBigDecimal("existentes");
        BigDecimal reservadas = rs.getBigDecimal("reservadas");
        BigDecimal bloqueadas = rs.getBigDecimal("bloqueadas");
        BigDecimal bloqueoGlobal = rs.getBigDecimal("bloqueo_global");
        Alcance alcance = Alcance.LOTE;
        if (lote == null) {
            if (!requiereLote) alcance = Alcance.SIN_LOTE;
            else if (existentes != null && existentes.signum() == 0) alcance = Alcance.RESERVA_SIN_LOTE_ASIGNADO;
            else alcance = Alcance.STOCK_HISTORICO_SIN_LOTE;
        }
        var global = calcular(rs.getBigDecimal("existentes_global"), rs.getBigDecimal("reservadas_global"),
                rs.getBigDecimal("bloqueadas_global"));
        var local = calcular(existentes, reservadas,
                bloqueadas == null || bloqueoGlobal == null ? null : bloqueadas.add(bloqueoGlobal));
        boolean resumenGlobal = alcance == Alcance.RESERVA_SIN_LOTE_ASIGNADO;
        boolean calculable = rs.getBoolean("lote_valido") && global != null && (resumenGlobal || local != null);
        // El límite del almacén también interviene en cada lote, incluso al filtrar por lote.
        boolean asignacionPendiente = lote != null && rs.getBoolean("reserva_sin_lote");
        boolean verificable = calculable && !asignacionPendiente
                && (global.reservadas().signum() == 0 || global.bloqueadas().signum() == 0);
        BigDecimal minimoGarantizado = null;
        BigDecimal disponibles = null;
        BigDecimal deficit = null;
        if (calculable) {
            minimoGarantizado = resumenGlobal ? global.disponibles() : local.disponibles().min(global.disponibles());
            if (alcance == Alcance.STOCK_HISTORICO_SIN_LOTE) minimoGarantizado = BigDecimal.ZERO;
        }
        if (verificable) {
            disponibles = minimoGarantizado;
            deficit = resumenGlobal ? global.deficit() : local.deficit().max(global.deficit());
        }
        return new ExistenciaInventarioResponseDto(rs.getObject("articulo_id", UUID.class),
                rs.getString("articulo_codigo"), rs.getString("articulo_nombre"), rs.getString("unidad"),
                rs.getObject("almacen_id", UUID.class), rs.getString("almacen_nombre"), lote, rs.getString("lote_codigo"),
                alcance, rs.getBoolean("articulo_activo"), rs.getBoolean("almacen_activo"),
                existentes, reservadas, bloqueadas, bloqueoGlobal, disponibles, deficit, minimoGarantizado,
                verificable ? Estado.VERIFICADO : Estado.NO_VERIFICADO);
    }

    private static DisponibilidadInventario.Saldo calcular(BigDecimal existentes, BigDecimal reservadas,
                                                           BigDecimal bloqueadas) {
        if (existentes == null || existentes.signum() < 0 || reservadas == null || bloqueadas == null) return null;
        return DisponibilidadInventario.calcular(existentes, reservadas, bloqueadas, BigDecimal.ZERO);
    }
}
