package edu.upb.optifacotry.service;

import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class PorcionLoteService {
    private static final String LECTURA =
            "@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD', 'OPERACION', 'SUPERVISION_PRODUCCION')";
    private static final String ESCRITURA =
            "@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')";
    private final JdbcTemplate jdbc;
    private final PermisosService permisos;

    public PorcionLoteService(JdbcTemplate jdbc, PermisosService permisos) {
        this.jdbc = jdbc;
        this.permisos = permisos;
    }

    @PreAuthorize(ESCRITURA)
    @Transactional
    public Porcion crearRaiz(UUID loteId, BigDecimal cantidad) {
        validarCantidad(cantidad);
        var origen = jdbc.query("""
                SELECT op.id AS origen_id, o.id AS orden_id, o.area_id, p.unidad
                FROM lotes l JOIN operaciones_orden op ON op.id = l.operacion_origen_id
                JOIN ordenes_produccion o ON o.id = op.orden_id
                LEFT JOIN versiones_producto v ON v.id = o.version_id
                LEFT JOIN productos p ON p.id = v.producto_id
                WHERE l.id = ? FOR UPDATE OF l, op, o
                """, (rs, row) -> new Origen(rs.getObject("origen_id", UUID.class),
                rs.getObject("orden_id", UUID.class), rs.getObject("area_id", UUID.class),
                rs.getString("unidad")), loteId).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(loteId));
        verificarArea(origen.areaId());
        if (origen.unidad() == null || origen.unidad().isBlank()) {
            throw new ConflictException("El producto de la orden requiere una unidad.");
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM porciones_lote WHERE lote_id = ? AND padre_id IS NULL)
                """, Boolean.class, loteId))) {
            throw new ConflictException("El lote ya tiene una porción raíz.");
        }
        return insertar(loteId, origen.operacionId(), origen.ordenId(), null, cantidad, origen.unidad());
    }

    @PreAuthorize(LECTURA)
    @Transactional(readOnly = true)
    public Porcion consultar(UUID id) {
        return buscar(id, false);
    }

    @PreAuthorize(LECTURA)
    @Transactional(readOnly = true)
    public List<Paso> historial(UUID id) {
        buscar(id, false);
        return jdbc.query("""
                SELECT id, operacion_id, tipo, responsable_id, registrado_en
                FROM pasos_porcion_lote WHERE porcion_id = ? ORDER BY registrado_en, id
                """, (rs, row) -> new Paso(rs.getObject("id", UUID.class), id,
                rs.getObject("operacion_id", UUID.class), TipoPaso.valueOf(rs.getString("tipo")),
                rs.getObject("responsable_id", UUID.class),
                rs.getObject("registrado_en", OffsetDateTime.class)), id);
    }

    @PreAuthorize(ESCRITURA)
    @Transactional
    public List<Porcion> dividir(UUID id, List<BigDecimal> cantidades) {
        if (cantidades == null || cantidades.size() < 2) {
            throw new InvalidRequestException("La división requiere al menos dos cantidades.");
        }
        cantidades.forEach(PorcionLoteService::validarCantidad);
        var padre = activa(id);
        var suma = cantidades.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (suma.compareTo(padre.cantidad()) != 0) {
            throw new InvalidRequestException("Las cantidades deben sumar la cantidad de la porción.");
        }
        cambiarEstado(id, "DIVIDIDA");
        return cantidades.stream().map(cantidad -> insertar(padre.loteId(), padre.operacionOrigenId(),
                padre.ordenId(), id, cantidad, padre.unidad())).toList();
    }

    @PreAuthorize(ESCRITURA)
    @Transactional
    public Paso registrarPaso(UUID id, UUID operacionId, TipoPaso tipo) {
        var porcion = activa(id);
        if (operacionId == null || tipo == null) {
            throw new InvalidRequestException("El paso requiere una operación y un tipo.");
        }
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM operaciones_orden WHERE id = ? AND orden_id = ?)
                """, Boolean.class, operacionId, porcion.ordenId()))) {
            throw new InvalidRequestException("La operación debe pertenecer a la orden de la porción.");
        }
        UUID pasoId = UUID.randomUUID();
        UUID responsable = permisos.actorActual().usuarioId();
        var registradoEn = jdbc.queryForObject("""
                INSERT INTO pasos_porcion_lote (id, porcion_id, orden_id, operacion_id, tipo, responsable_id)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING registrado_en
                """, OffsetDateTime.class, pasoId, id, porcion.ordenId(), operacionId, tipo.name(), responsable);
        if (tipo == TipoPaso.ACEPTACION) {
            cambiarEstado(id, "ACEPTADA");
        } else if (tipo == TipoPaso.DESCARTE) {
            cambiarEstado(id, "DESCARTADA");
        }
        return new Paso(pasoId, id, operacionId, tipo, responsable, registradoEn);
    }

    private Porcion activa(UUID id) {
        var porcion = buscar(id, true);
        if (!"ACTIVA".equals(porcion.estado())) {
            throw new ConflictException("La porción ya fue dividida o tiene un resultado definitivo.");
        }
        return porcion;
    }

    private Porcion buscar(UUID id, boolean bloquear) {
        String consulta = """
                SELECT p.*, o.area_id FROM porciones_lote p
                JOIN ordenes_produccion o ON o.id = p.orden_id WHERE p.id = ?
                """;
        return jdbc.query(bloquear ? consulta + " FOR UPDATE OF p" : consulta, (rs, row) -> {
            verificarArea(rs.getObject("area_id", UUID.class));
            return new Porcion(id, rs.getObject("lote_id", UUID.class), rs.getObject("padre_id", UUID.class),
                    rs.getObject("origen_id", UUID.class), rs.getObject("orden_id", UUID.class),
                    rs.getBigDecimal("cantidad"), rs.getString("unidad"), rs.getString("estado"));
        }, id).stream().findFirst().orElseThrow(() -> new ResourceNotFoundException(id));
    }

    private Porcion insertar(UUID lote, UUID origen, UUID orden, UUID padre, BigDecimal cantidad, String unidad) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO porciones_lote (id, lote_id, origen_id, orden_id, padre_id, cantidad, unidad, estado)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVA')
                """, id, lote, origen, orden, padre, cantidad, unidad);
        return new Porcion(id, lote, padre, origen, orden, cantidad, unidad, "ACTIVA");
    }

    private void cambiarEstado(UUID id, String estado) {
        jdbc.update("UPDATE porciones_lote SET estado = ? WHERE id = ?", estado, id);
    }

    private void verificarArea(UUID areaId) {
        AmbitoAreas.verificar(permisos.actorActual().areas(), () -> AmbitoAreas.presentes(areaId));
    }

    private static void validarCantidad(BigDecimal cantidad) {
        if (cantidad == null || cantidad.signum() <= 0 || cantidad.scale() > 16_383
                || (long) cantidad.precision() - cantidad.scale() > 131_072) {
            throw new InvalidRequestException("La cantidad debe ser positiva y estar dentro del rango decimal admitido.");
        }
    }

    private record Origen(UUID operacionId, UUID ordenId, UUID areaId, String unidad) {}
    public record Porcion(UUID id, UUID loteId, UUID porcionPadreId, UUID operacionOrigenId,
                          UUID ordenId, BigDecimal cantidad, String unidad, String estado) {}
    public record Paso(UUID id, UUID porcionId, UUID operacionOrdenId, TipoPaso tipo,
                       UUID responsableId, OffsetDateTime registradoEn) {}
    public enum TipoPaso { PROCESO, REPROCESO, ACEPTACION, DESCARTE }
}
