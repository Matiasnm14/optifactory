package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.ExistenciaInventarioResponseDto;
import edu.upb.optifacotry.repository.dto.response.ExistenciaInventarioResponseDto.Alcance;
import edu.upb.optifacotry.repository.dto.response.ExistenciaInventarioResponseDto.Estado;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

@Service
public class ConsultaExistenciasService {
    private static final String DATOS = """
            WITH movimientos AS (
                SELECT articulo_id, almacen_id, lote_id,
                    CASE WHEN bool_or(cantidad IS NULL OR cantidad <= 0 OR tipo IS NULL
                        OR tipo NOT IN ('ENTRADA', 'SALIDA', 'DEVOLUCION')) THEN NULL
                    ELSE sum(CASE WHEN tipo = 'SALIDA' THEN -cantidad ELSE cantidad END) END AS cantidad
                FROM movimientos_inventario
                GROUP BY articulo_id, almacen_id, lote_id
            ), reservas AS (
                SELECT articulo_id, almacen_id, lote_id,
                    CASE WHEN bool_or(cantidad IS NULL OR cantidad < 0) THEN NULL ELSE sum(cantidad) END AS cantidad
                FROM reservas_materiales
                WHERE upper(btrim(coalesce(estado, ''))) NOT IN ('LIBERADA', 'CANCELADA', 'CONSUMIDA')
                GROUP BY articulo_id, almacen_id, lote_id
            ), liberaciones AS (
                SELECT bloqueo_id, sum(cantidad) AS cantidad
                FROM disposiciones_lote
                WHERE upper(btrim(decision)) = 'LIBERACION' AND cantidad > 0
                GROUP BY bloqueo_id
            ), bloqueos AS (
                SELECT l.articulo_id, b.almacen_id, b.lote_id,
                    CASE WHEN bool_or(b.cantidad IS NULL OR b.cantidad < 0) THEN NULL
                         ELSE sum(greatest(b.cantidad - coalesce(d.cantidad, 0), 0)) END AS cantidad
                FROM bloqueos_lote b
                JOIN lotes l ON l.id = b.lote_id
                LEFT JOIN liberaciones d ON d.bloqueo_id = b.id
                GROUP BY l.articulo_id, b.almacen_id, b.lote_id
            ), saldos AS (
                SELECT articulo_id, almacen_id, lote_id FROM movimientos
                UNION SELECT articulo_id, almacen_id, lote_id FROM reservas
                UNION SELECT articulo_id, almacen_id, lote_id FROM bloqueos WHERE almacen_id IS NOT NULL
            ), visibles AS (
                SELECT s.*, a.codigo AS articulo_codigo, a.nombre AS articulo_nombre, a.unidad,
                    a.requiere_lote, al.nombre AS almacen_nombre, l.codigo AS lote_codigo
                FROM saldos s
                JOIN articulos a ON a.id = s.articulo_id
                JOIN almacenes al ON al.id = s.almacen_id
                LEFT JOIN lotes l ON l.id = s.lote_id
                LEFT JOIN operaciones_orden op ON op.id = l.operacion_origen_id
                LEFT JOIN ordenes_produccion o ON o.id = op.orden_id
                WHERE (s.lote_id IS NULL OR l.articulo_id = a.id)
                  AND (l.operacion_origen_id IS NULL OR o.area_id IN (:areas))
                  AND (cast(:articuloId AS uuid) IS NULL OR s.articulo_id = cast(:articuloId AS uuid))
                  AND (cast(:almacenId AS uuid) IS NULL OR s.almacen_id = cast(:almacenId AS uuid))
                  AND (cast(:loteId AS uuid) IS NULL OR s.lote_id = cast(:loteId AS uuid))
            )
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final PermisosService permisos;

    public ConsultaExistenciasService(NamedParameterJdbcTemplate jdbc, PermisosService permisos) {
        this.jdbc = jdbc;
        this.permisos = permisos;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<ExistenciaInventarioResponseDto> listar(UUID articuloId, UUID almacenId, UUID loteId, Pageable pageable) {
        if (pageable.getSort().isSorted()) {
            throw new InvalidRequestException("La consulta se ordena por artículo, almacén y lote.");
        }
        var areas = permisos.actorActual().areas();
        if (areas.isEmpty()) return Page.empty(pageable);

        var parametros = new MapSqlParameterSource("areas", areas)
                .addValue("articuloId", articuloId).addValue("almacenId", almacenId).addValue("loteId", loteId)
                .addValue("limite", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        long total = jdbc.queryForObject(DATOS + "SELECT count(*) FROM visibles", parametros, Long.class);
        if (total == 0) return Page.empty(pageable);

        var resultados = jdbc.query(DATOS + """
                SELECT s.*,
                    CASE WHEN m.articulo_id IS NULL THEN 0 ELSE m.cantidad END AS existentes,
                    CASE WHEN r.articulo_id IS NULL THEN 0 ELSE r.cantidad END AS reservadas,
                    CASE WHEN (b.lote_id IS NOT NULL AND b.cantidad IS NULL)
                           OR (g.lote_id IS NOT NULL AND g.cantidad IS NULL) THEN NULL
                         ELSE coalesce(b.cantidad, 0) + coalesce(g.cantidad, 0) END AS bloqueadas,
                    (u.articulo_id IS NOT NULL AND (u.cantidad IS NULL OR u.cantidad > 0)) AS reserva_sin_asignar
                FROM visibles s
                LEFT JOIN movimientos m ON m.articulo_id = s.articulo_id AND m.almacen_id = s.almacen_id
                    AND m.lote_id IS NOT DISTINCT FROM s.lote_id
                LEFT JOIN reservas r ON r.articulo_id = s.articulo_id AND r.almacen_id = s.almacen_id
                    AND r.lote_id IS NOT DISTINCT FROM s.lote_id
                LEFT JOIN reservas u ON u.articulo_id = s.articulo_id AND u.almacen_id = s.almacen_id AND u.lote_id IS NULL
                LEFT JOIN bloqueos b ON b.articulo_id = s.articulo_id AND b.almacen_id = s.almacen_id AND b.lote_id = s.lote_id
                LEFT JOIN bloqueos g ON g.articulo_id = s.articulo_id AND g.almacen_id IS NULL AND g.lote_id = s.lote_id
                ORDER BY s.articulo_id, s.almacen_id, s.lote_id NULLS FIRST
                LIMIT :limite OFFSET :offset
                """, parametros, (rs, fila) -> toResponse(rs));
        return new PageImpl<>(resultados, pageable, total);
    }

    private static ExistenciaInventarioResponseDto toResponse(ResultSet rs) throws SQLException {
        UUID lote = rs.getObject("lote_id", UUID.class);
        boolean requiereLote = rs.getBoolean("requiere_lote");
        Alcance alcance = lote != null ? Alcance.LOTE
                : requiereLote ? Alcance.RESERVA_SIN_LOTE_ASIGNADO : Alcance.SIN_LOTE;
        BigDecimal existentes = rs.getBigDecimal("existentes");
        BigDecimal reservadas = rs.getBigDecimal("reservadas");
        BigDecimal bloqueadas = rs.getBigDecimal("bloqueadas");
        boolean verificable = alcance != Alcance.RESERVA_SIN_LOTE_ASIGNADO
                && !(lote != null && rs.getBoolean("reserva_sin_asignar"))
                && existentes != null && existentes.signum() >= 0 && reservadas != null && bloqueadas != null
                && (reservadas.signum() == 0 || bloqueadas.signum() == 0);
        var saldo = verificable
                ? DisponibilidadInventario.calcular(existentes, reservadas, bloqueadas, BigDecimal.ZERO) : null;
        return new ExistenciaInventarioResponseDto(rs.getObject("articulo_id", UUID.class),
                rs.getString("articulo_codigo"), rs.getString("articulo_nombre"), rs.getString("unidad"),
                rs.getObject("almacen_id", UUID.class), rs.getString("almacen_nombre"), lote, rs.getString("lote_codigo"),
                alcance, existentes, reservadas, bloqueadas, saldo == null ? null : saldo.disponibles(),
                saldo == null ? null : saldo.deficit(), saldo == null ? Estado.NO_VERIFICADO : Estado.VERIFICADO);
    }
}
