package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.DisponibilidadMaterialProduccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.ExistenciaInventarioResponseDto;
import edu.upb.optifacotry.repository.dto.response.ExistenciaInventarioResponseDto.Alcance;
import edu.upb.optifacotry.repository.dto.response.ExistenciaInventarioResponseDto.Estado;
import edu.upb.optifacotry.repository.entity.UsoInventario;
import edu.upb.optifacotry.repository.repos.OperacionOrdenRepository;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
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
import java.util.Set;
import java.util.UUID;

@Service
public class ConsultaExistenciasService {
    private static final String DATOS = """
            WITH saldos AS (
                SELECT * FROM saldo_inventario_calidad(:articuloId, :almacenId, :loteId, :uso, NULL, NULL, 0)
            ), cruces AS (
                SELECT articulo_id, almacen_id,
                    bool_or(lote_id IS NOT NULL AND reservadas > cruce AND bloqueadas + bloqueo_global > cruce
                        OR reserva_sin_lote AND bloqueadas_global > cruce_global) AS cruce_global_incierto,
                    bool_or(cruce_recepcion_incierto) AS cruce_recepcion_global_incierto
                FROM saldos
                GROUP BY articulo_id, almacen_id
            ), visibles AS (
                SELECT s.*,
                    c.cruce_global_incierto,
                    c.cruce_recepcion_global_incierto,
                    a.codigo AS articulo_codigo, a.nombre AS articulo_nombre, a.unidad,
                    a.activo AS articulo_activo, al.activo AS almacen_activo,
                    a.requiere_lote, al.nombre AS almacen_nombre,
                    CASE WHEN l.articulo_id = a.id THEN l.codigo END AS lote_codigo,
                    (s.lote_id IS NULL OR l.articulo_id IS NOT DISTINCT FROM a.id) AS lote_valido
                FROM saldos s JOIN cruces c USING (articulo_id, almacen_id)
                JOIN articulos a ON a.id = s.articulo_id
                JOIN almacenes al ON al.id = s.almacen_id
                LEFT JOIN lotes l ON l.id = s.lote_id
                LEFT JOIN operaciones_orden op ON op.id = l.operacion_origen_id
                LEFT JOIN ordenes_produccion o ON o.id = op.orden_id
                WHERE ((l.operacion_origen_id IS NULL AND (l.area_id IS NULL OR l.area_id IN (:areas)))
                        OR o.area_id IN (:areas))
                  AND (cast(:loteId AS uuid) IS NULL OR s.lote_id = cast(:loteId AS uuid))
                  AND (cast(:operacionId AS uuid) IS NULL OR EXISTS (
                        SELECT 1 FROM materiales_requeridos m
                        WHERE m.operacion_id = cast(:operacionId AS uuid) AND m.articulo_id = s.articulo_id))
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
    private final OperacionOrdenRepository operaciones;
    private final EntidadesJpa entidades;

    public ConsultaExistenciasService(NamedParameterJdbcTemplate jdbc, PermisosService permisos,
                                      OperacionOrdenRepository operaciones, EntidadesJpa entidades) {
        this.jdbc = jdbc;
        this.permisos = permisos;
        this.operaciones = operaciones;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<ExistenciaInventarioResponseDto> listar(UUID articuloId, UUID almacenId, UUID loteId,
                                                        boolean ocultarEnCero, UsoInventario uso, Pageable pageable) {
        return consultar(articuloId, almacenId, loteId, ocultarEnCero, uso, null, permisos.actorActual().areas(), pageable);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<DisponibilidadMaterialProduccionResponseDto> paraOperacion(UUID id, UUID articuloId, UUID almacenId,
                                                                           UUID loteId, Pageable pageable) {
        var areas = permisos.actorActual().areas();
        var operacion = operaciones.findOne((r, c, b) -> b.and(b.equal(r.get("id"), id),
                        r.get("orden").get("area").get("id").in(areas)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
        UUID operacionProductoId = entidades.id(operacion.getOperacionProducto());
        if (operacionProductoId == null) {
            return Page.empty(pageable);
        }
        return consultar(articuloId, almacenId, loteId, false, UsoInventario.CONSUMO_PRODUCCION, operacionProductoId,
                areas, pageable).map(s -> new DisponibilidadMaterialProduccionResponseDto(
                s.articuloId(), s.almacenId(), s.loteId(), s.unidad(), s.disponibles(), s.minimoGarantizado(), s.estado()));
    }

    private Page<ExistenciaInventarioResponseDto> consultar(UUID articuloId, UUID almacenId, UUID loteId,
            boolean ocultarEnCero, UsoInventario uso, UUID operacionId, Set<UUID> areas, Pageable pageable) {
        if (areas.isEmpty()) return Page.empty(pageable);
        var parametros = new MapSqlParameterSource("areas", areas)
                .addValue("articuloId", articuloId).addValue("almacenId", almacenId).addValue("loteId", loteId)
                .addValue("uso", uso.name()).addValue("operacionId", operacionId)
                .addValue("ocultarEnCero", ocultarEnCero)
                .addValue("limite", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        return jdbc.query(DATOS, parametros, rs -> {
            if (!rs.next()) return Page.empty(pageable);
            long total = rs.getLong("total");
            var resultados = new ArrayList<ExistenciaInventarioResponseDto>();
            do {
                if (rs.getObject("articulo_id") != null) resultados.add(toResponse(rs, uso));
            } while (rs.next());
            return new PageImpl<>(resultados, pageable, total);
        });
    }

    private static ExistenciaInventarioResponseDto toResponse(ResultSet rs, UsoInventario uso) throws SQLException {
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
        BigDecimal cruce = rs.getBigDecimal("cruce");
        BigDecimal cruceGlobal = rs.getBigDecimal("cruce_global");
        var global = SaldoInventarioCalidad.calcular(rs.getBigDecimal("existentes_global"), rs.getBigDecimal("reservadas_global"),
                rs.getBigDecimal("bloqueadas_global"), cruceGlobal);
        var local = SaldoInventarioCalidad.calcular(existentes, reservadas,
                bloqueadas == null || bloqueoGlobal == null ? null : bloqueadas.add(bloqueoGlobal), cruce);
        boolean resumenGlobal = alcance == Alcance.RESERVA_SIN_LOTE_ASIGNADO;
        boolean calculable = rs.getBoolean("lote_valido") && global != null && (resumenGlobal || local != null);
        // El límite del almacén también interviene en cada lote, incluso al filtrar por lote.
        boolean asignacionPendiente = lote != null && rs.getBoolean("reserva_sin_lote");
        boolean globalVerificado = !rs.getBoolean("cruce_global_incierto");
        boolean cruceRecepcionIncierto = rs.getBoolean(resumenGlobal
                ? "cruce_recepcion_global_incierto" : "cruce_recepcion_incierto");
        boolean verificable = calculable && !asignacionPendiente && !cruceRecepcionIncierto
                && (resumenGlobal ? globalVerificado
                : (local.reservadas().compareTo(cruce) == 0 || local.bloqueadas().compareTo(cruce) == 0)
                  && (globalVerificado || (global.disponibles().compareTo(local.disponibles()) >= 0
                                           && global.deficit().compareTo(local.deficit()) <= 0)));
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
                verificable ? Estado.VERIFICADO : Estado.NO_VERIFICADO, uso, resumenGlobal ? cruceGlobal : cruce);
    }
}
