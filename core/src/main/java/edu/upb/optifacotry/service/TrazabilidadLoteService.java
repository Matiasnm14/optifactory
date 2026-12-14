package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.TrazabilidadLoteResponseDto;
import edu.upb.optifacotry.repository.dto.response.TrazabilidadLoteResponseDto.Maquina;
import edu.upb.optifacotry.repository.dto.response.TrazabilidadLoteResponseDto.Origen;
import edu.upb.optifacotry.repository.dto.response.TrazabilidadLoteResponseDto.Producto;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class TrazabilidadLoteService {
    private final LoteService lotes;
    private final PermisosService permisos;
    private final ConsumosLote consumos;
    private final CalidadTrazabilidad calidad;
    private final JdbcTemplate jdbc;

    public TrazabilidadLoteService(LoteService lotes, PermisosService permisos, ConsumosLote consumos,
                                   CalidadTrazabilidad calidad, JdbcTemplate jdbc) {
        this.lotes = lotes;
        this.permisos = permisos;
        this.consumos = consumos;
        this.calidad = calidad;
        this.jdbc = jdbc;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TrazabilidadLoteResponseDto consultar(UUID id) {
        var actor = permisos.actorActual();
        var lote = lotes.findById(id);
        var origen = origen(id, lote.operacionOrigenId(), lote.areaId());
        List<Maquina> maquinas = origen == null ? List.of() : maquinas(origen.ordenId(), lote.areaId());
        var entradas = origen == null ? new ConsumosLote.Resultado(List.of(), 0, 0, Set.of())
                : consumos.materiales(id, actor.areas());
        var salidas = consumos.usos(id, actor.areas());
        var materiales = entradas.visibles();
        var usos = salidas.visibles();
        var enlaces = consumos.productos(salidas.operaciones(), actor.areas());
        var productos = productos(enlaces);
        var controles = calidad.consultar(id, origen == null ? null : origen.ordenId(), actor);
        var faltantes = new ArrayList<String>();
        if (entradas.sinArea() > 0) faltantes.add("Consumos de materiales sin área identificada (" + entradas.sinArea() + ").");
        if (entradas.ocultos() > 0) faltantes.add("Consumos de materiales fuera de tu ámbito (" + entradas.ocultos() + ").");
        if (salidas.sinArea() > 0) faltantes.add("Usos sin área identificada (" + salidas.sinArea() + ").");
        if (salidas.ocultos() > 0) faltantes.add("Usos fuera de tu ámbito (" + salidas.ocultos() + ").");
        long ocultos = enlaces.stream().filter(p -> !p.visible()).map(ConsumosLote.Producto::loteId).distinct().count();
        if (ocultos > 0) faltantes.add("Lotes producidos fuera de tu ámbito (" + ocultos + ").");
        if (lote.articuloId() == null) faltantes.add("El lote no tiene artículo identificado.");
        if (origen != null) {
            if (!"REGISTRO_PRODUCCION".equals(origen.fuenteLinea())) {
                faltantes.add("Sin línea de fabricación acreditada para el lote.");
            }
            if (maquinas.stream().noneMatch(m -> "ENVIO_ORDEN".equals(m.vinculo()))) {
                faltantes.add("Sin máquina identificada por envío de la orden.");
            }
            if (entradas.vacio()) faltantes.add("Sin consumos netos registrados para las operaciones del lote.");
            if (materiales.stream().anyMatch(c -> c.loteId() == null)) {
                faltantes.add("Hay consumos sin lote de material identificado.");
            }
        } else if (lote.operacionOrigenId() != null) {
            faltantes.add("La operación de origen no tiene una orden visible.");
        } else if (salidas.vacio()) {
            faltantes.add("Sin operación de origen ni consumos de producción registrados.");
        }
        if (Stream.concat(materiales.stream(), usos.stream()).anyMatch(c -> c.cantidadNeta() == null)) {
            faltantes.add("Hay movimientos cuya cantidad neta no se puede verificar.");
        }
        var vinculadas = enlaces.stream().map(ConsumosLote.Producto::operacionId).collect(Collectors.toSet());
        if (usos.stream().anyMatch(u -> u.cantidadNeta() != null && !vinculadas.contains(u.operacionOrdenId()))) {
            faltantes.add("Hay operaciones de consumo sin lote producido vinculado.");
        }
        if (controles.inspecciones().isEmpty()) faltantes.add("Sin inspecciones visibles del lote o de su orden.");
        return new TrazabilidadLoteResponseDto(lote, origen, maquinas, materiales, usos, productos, controles, faltantes);
    }

    private Origen origen(UUID lote, UUID operacion, UUID area) {
        if (operacion == null) return null;
        return jdbc.query("""
                SELECT o.id, o.codigo, p.nombre,
                       coalesce(f.id, actual.id) AS linea_id,
                       CASE WHEN f.id IS NOT NULL THEN f.nombre ELSE actual.nombre END AS linea,
                       CASE WHEN f.id IS NOT NULL THEN 'REGISTRO_PRODUCCION'
                            WHEN actual.id IS NOT NULL THEN 'ASIGNACION_ACTUAL' END AS fuente_linea
                FROM operaciones_orden op JOIN ordenes_produccion o ON o.id = op.orden_id
                LEFT JOIN operaciones_producto p ON p.id = op.operacion_producto_id
                LEFT JOIN porciones_lote raiz ON raiz.lote_id = ? AND raiz.padre_id IS NULL
                    AND raiz.origen_id = op.id AND raiz.orden_id = o.id
                LEFT JOIN registros_produccion r ON r.id = raiz.registro_produccion_id AND r.operacion_orden_id = op.id
                LEFT JOIN lineas f ON f.id = r.linea_id AND f.area_id = o.area_id
                LEFT JOIN lineas actual ON actual.id = o.linea_id AND actual.area_id = o.area_id
                WHERE op.id = ? AND o.area_id = ?
                """, (rs, n) -> new Origen(rs.getObject(1, UUID.class), rs.getString(2), operacion,
                rs.getString(3), rs.getObject("linea_id", UUID.class), rs.getString("linea"),
                rs.getString("fuente_linea")), lote, operacion, area).stream().findFirst().orElse(null);
    }

    private List<Maquina> maquinas(UUID orden, UUID area) {
        return jdbc.query("""
                WITH enviadas AS (
                    SELECT DISTINCT maquina_id FROM envios_ordenes
                    WHERE orden_id = ? AND maquina_id IS NOT NULL
                )
                SELECT m.id, CASE WHEN l.area_id = o.area_id THEN m.codigo END AS codigo,
                       CASE WHEN l.area_id = o.area_id THEN m.nombre END AS nombre,
                       CASE WHEN e.maquina_id IS NOT NULL THEN 'ENVIO_ORDEN' ELSE 'LINEA_ACTUAL' END
                FROM ordenes_produccion o
                JOIN maquinas m ON m.linea_id = o.linea_id OR m.id IN (SELECT maquina_id FROM enviadas)
                LEFT JOIN lineas l ON l.id = m.linea_id
                LEFT JOIN enviadas e ON e.maquina_id = m.id
                WHERE o.id = ? AND o.area_id = ? AND (l.area_id = o.area_id OR e.maquina_id IS NOT NULL)
                ORDER BY codigo, m.id
                """, (rs, n) -> new Maquina(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                rs.getString(4)), orden, orden, area);
    }

    private List<Producto> productos(List<ConsumosLote.Producto> relaciones) {
        var porLote = relaciones.stream().filter(ConsumosLote.Producto::visible)
                .collect(Collectors.groupingBy(ConsumosLote.Producto::loteId, LinkedHashMap::new, Collectors.toList()));
        return porLote.values().stream().map(enlaces -> {
            var p = enlaces.getFirst();
            return new Producto(p.loteId(), p.codigo(), p.ordenId(), p.codigoOrden(),
                    enlaces.stream().map(ConsumosLote.Producto::operacionId).toList());
        }).toList();
    }
}
