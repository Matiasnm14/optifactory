package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.ConsumoLoteResponseDto;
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
        var origen = origen(lote.operacionOrigenId(), lote.areaId());
        List<Maquina> maquinas = origen == null ? List.of() : maquinas(origen.ordenId(), lote.areaId());
        List<ConsumoLoteResponseDto> materiales = origen == null ? List.of() : consumos.materiales(id, actor.areas());
        var usos = consumos.usos(id, actor.areas());
        var operaciones = usos.stream().filter(c -> c.cantidadNeta() != null)
                .map(ConsumoLoteResponseDto::operacionOrdenId).collect(Collectors.toSet());
        var productos = productos(operaciones, actor.areas());
        var controles = calidad.consultar(id, origen == null ? null : origen.ordenId(), actor);
        var faltantes = new ArrayList<String>();
        if (lote.articuloId() == null) faltantes.add("El lote no tiene artículo identificado.");
        if (origen != null) {
            if (origen.lineaId() == null) faltantes.add("Sin línea de producción registrada.");
            if (maquinas.stream().noneMatch(m -> "ENVIO_ORDEN".equals(m.vinculo()))) {
                faltantes.add("Sin máquina identificada por envío de la orden.");
            }
            if (materiales.isEmpty()) faltantes.add("Sin consumos netos registrados para las operaciones del lote.");
            if (materiales.stream().anyMatch(c -> c.loteId() == null)) {
                faltantes.add("Hay consumos sin lote de material identificado.");
            }
        } else if (usos.isEmpty()) {
            faltantes.add("Sin operación de origen ni consumos de producción registrados.");
        }
        if (Stream.concat(materiales.stream(), usos.stream()).anyMatch(c -> c.cantidadNeta() == null)) {
            faltantes.add("Hay movimientos cuya cantidad neta no se puede verificar.");
        }
        var vinculadas = productos.stream().flatMap(p -> p.operacionesOrdenIds().stream()).collect(Collectors.toSet());
        if (!vinculadas.containsAll(operaciones)) faltantes.add("Hay operaciones de consumo sin lote producido vinculado.");
        if (controles.inspecciones().isEmpty()) faltantes.add("Sin inspecciones visibles del lote o de su orden.");
        return new TrazabilidadLoteResponseDto(lote, origen, maquinas, materiales, usos, productos, controles, faltantes);
    }

    private Origen origen(UUID operacion, UUID area) {
        if (operacion == null) return null;
        return jdbc.queryForObject("""
                SELECT o.id, o.codigo, p.nombre, l.id, l.nombre
                FROM operaciones_orden op JOIN ordenes_produccion o ON o.id = op.orden_id
                LEFT JOIN operaciones_producto p ON p.id = op.operacion_producto_id
                LEFT JOIN lineas l ON l.id = o.linea_id AND l.area_id = o.area_id
                WHERE op.id = ? AND o.area_id = ?
                """, (rs, n) -> new Origen(rs.getObject(1, UUID.class), rs.getString(2), operacion,
                rs.getString(3), rs.getObject(4, UUID.class), rs.getString(5)), operacion, area);
    }

    private List<Maquina> maquinas(UUID orden, UUID area) {
        return jdbc.query("""
                SELECT m.id, m.codigo, m.nombre,
                       CASE WHEN e.maquina_id IS NOT NULL THEN 'ENVIO_ORDEN' ELSE 'LINEA_ACTUAL' END
                FROM ordenes_produccion o
                JOIN lineas l ON l.area_id = o.area_id
                JOIN maquinas m ON m.linea_id = l.id
                LEFT JOIN (SELECT DISTINCT maquina_id FROM envios_ordenes WHERE orden_id = ?) e ON e.maquina_id = m.id
                WHERE o.id = ? AND o.area_id = ? AND (l.id = o.linea_id OR e.maquina_id IS NOT NULL)
                ORDER BY m.codigo, m.id
                """, (rs, n) -> new Maquina(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                rs.getString(4)), orden, orden, area);
    }

    private List<Producto> productos(Set<UUID> operaciones, Set<UUID> areas) {
        var porLote = consumos.productos(operaciones, areas).stream()
                .collect(Collectors.groupingBy(ConsumosLote.Producto::loteId, LinkedHashMap::new, Collectors.toList()));
        return porLote.values().stream().map(enlaces -> {
            var p = enlaces.getFirst();
            return new Producto(p.loteId(), p.codigo(), p.ordenId(), p.codigoOrden(),
                    enlaces.stream().map(ConsumosLote.Producto::operacionId).toList());
        }).toList();
    }
}
