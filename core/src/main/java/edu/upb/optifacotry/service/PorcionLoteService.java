package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.repos.CorreccionProduccionRepository;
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
    private final CorreccionProduccionRepository correcciones;

    public PorcionLoteService(JdbcTemplate jdbc, PermisosService permisos,
                              CorreccionProduccionRepository correcciones) {
        this.jdbc = jdbc;
        this.permisos = permisos;
        this.correcciones = correcciones;
    }

    @PreAuthorize(ESCRITURA)
    @Transactional
    public Porcion crearRaiz(UUID loteId, UUID registroId) {
        if (registroId == null) {
            throw new InvalidRequestException("La raíz requiere un registro de producción de origen.");
        }
        var origen = jdbc.query("""
                SELECT op.id AS origen_id, o.id AS orden_id, o.area_id, p.unidad
                FROM lotes l JOIN operaciones_orden op ON op.id = l.operacion_origen_id
                JOIN ordenes_produccion o ON o.id = op.orden_id
                JOIN versiones_producto v ON v.id = o.version_id
                JOIN productos p ON p.id = v.producto_id
                WHERE l.id = ? FOR UPDATE OF l, op, o, v, p
                """, (rs, row) -> new Origen(rs.getObject("origen_id", UUID.class),
                rs.getObject("orden_id", UUID.class), rs.getObject("area_id", UUID.class),
                rs.getString("unidad")), loteId).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(loteId));
        verificarArea(origen.areaId());
        if (origen.unidad() == null || origen.unidad().isBlank()) {
            throw new ConflictException("El producto de la orden requiere una unidad.");
        }
        var raiz = jdbc.query("""
                SELECT id, registro_produccion_id FROM porciones_lote WHERE lote_id = ? AND padre_id IS NULL
                """, (rs, row) -> new Raiz(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), loteId);
        if (!raiz.isEmpty()) {
            if (registroId.equals(raiz.getFirst().registroId())) return buscar(raiz.getFirst().id(), false);
            throw new ConflictException("El lote ya tiene una porción raíz con otro registro.");
        }
        verificarOrdenAbierta(origen.ordenId());
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM porciones_lote WHERE orden_id = ? AND unidad <> ?)
                """, Boolean.class, origen.ordenId(), origen.unidad()))) {
            throw new ConflictException("La unidad del producto difiere de la registrada para la orden.");
        }
        var totales = jdbc.query("""
                SELECT total FROM registros_produccion WHERE id = ? AND operacion_orden_id = ?
                """, (rs, row) -> rs.getBigDecimal(1), registroId, origen.operacionId());
        if (totales.isEmpty()) {
            throw new InvalidRequestException("El registro debe pertenecer a la operación de origen.");
        }
        // La operación y la orden siguen bloqueadas mientras se consulta y se usa la última corrección.
        BigDecimal cantidad = correcciones.findFirstByRegistro_IdAndRevisionIsNotNullOrderByRevisionDesc(registroId)
                .map(correccion -> correccion.getValoresNuevos().get("procesadas").decimalValue())
                .orElse(totales.getFirst());
        validarCantidad(cantidad);
        return insertar(loteId, origen.operacionId(), origen.ordenId(), null, cantidad, origen.unidad(), registroId);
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
        return pasos(id);
    }

    @PreAuthorize(LECTURA)
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<Traza> trazabilidad(UUID loteId) {
        UUID area = jdbc.query("""
                SELECT o.area_id FROM lotes l JOIN operaciones_orden op ON op.id = l.operacion_origen_id
                JOIN ordenes_produccion o ON o.id = op.orden_id WHERE l.id = ?
                """, (rs, row) -> rs.getObject(1, UUID.class), loteId).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(loteId));
        verificarArea(area);
        return jdbc.query("SELECT id FROM porciones_lote WHERE lote_id = ? ORDER BY padre_id NULLS FIRST, id",
                (rs, row) -> rs.getObject(1, UUID.class), loteId).stream()
                .map(id -> new Traza(buscar(id, false), pasos(id))).toList();
    }

    private List<Paso> pasos(UUID id) {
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
    public List<Porcion> dividir(UUID id, List<BigDecimal> cantidades, UUID clave) {
        if (clave == null || cantidades == null || cantidades.size() < 2) {
            throw new InvalidRequestException("La división requiere una clave y al menos dos cantidades.");
        }
        cantidades.forEach(PorcionLoteService::validarCantidad);
        var padre = buscar(id, true);
        UUID claveAnterior = jdbc.queryForObject("SELECT clave_division FROM porciones_lote WHERE id = ?", UUID.class, id);
        if (clave.equals(claveAnterior)) {
            var hijas = jdbc.query("SELECT id FROM porciones_lote WHERE padre_id = ? ORDER BY cantidad, id",
                    (rs, row) -> rs.getObject(1, UUID.class), id).stream().map(hija -> buscar(hija, false)).toList();
            var solicitadas = cantidades.stream().sorted().toList();
            if (hijas.size() != solicitadas.size() || !java.util.stream.IntStream.range(0, hijas.size())
                    .allMatch(i -> hijas.get(i).cantidad().compareTo(solicitadas.get(i)) == 0)) {
                throw new ConflictException("La clave de división ya está en uso con otras cantidades.");
            }
            return hijas;
        }
        verificarActiva(padre);
        verificarOrdenAbierta(padre.ordenId());
        var suma = cantidades.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (suma.compareTo(padre.cantidad()) != 0) {
            throw new InvalidRequestException("Las cantidades deben sumar la cantidad de la porción.");
        }
        jdbc.update("UPDATE porciones_lote SET estado = 'DIVIDIDA', clave_division = ? WHERE id = ?", clave, id);
        return cantidades.stream().sorted().map(cantidad -> insertar(padre.loteId(), padre.operacionOrigenId(),
                padre.ordenId(), id, cantidad, padre.unidad(), null)).toList();
    }

    @PreAuthorize(ESCRITURA)
    @Transactional
    public Paso registrarPaso(UUID id, UUID operacionId, TipoPaso tipo, UUID clave) {
        var porcion = buscar(id, true);
        if (operacionId == null || tipo == null || clave == null) {
            throw new InvalidRequestException("El paso requiere una operación, un tipo y una clave.");
        }
        UUID responsable = permisos.actorActual().usuarioId();
        var anterior = jdbc.query("""
                SELECT id, operacion_id, tipo, responsable_id, registrado_en
                FROM pasos_porcion_lote WHERE porcion_id = ? AND clave_operacion = ?
                """, (rs, row) -> new Paso(rs.getObject(1, UUID.class), id, rs.getObject(2, UUID.class),
                TipoPaso.valueOf(rs.getString(3)), rs.getObject(4, UUID.class),
                rs.getObject(5, OffsetDateTime.class)), id, clave);
        if (!anterior.isEmpty()) {
            var paso = anterior.getFirst();
            if (paso.operacionOrdenId().equals(operacionId) && paso.tipo() == tipo
                    && paso.responsableId().equals(responsable)) return paso;
            throw new ConflictException("La clave de paso ya está en uso.");
        }
        verificarActiva(porcion);
        UUID catalogo = jdbc.query("""
                SELECT operacion_producto_id FROM operaciones_orden
                WHERE id = ? AND orden_id = ? AND operacion_producto_id IS NOT NULL FOR UPDATE
                """, (rs, row) -> rs.getObject(1, UUID.class), operacionId, porcion.ordenId()).stream()
                .findFirst().orElseThrow(() -> new InvalidRequestException(
                        "La operación debe pertenecer a la orden y estar vinculada al catálogo."));
        UUID salida = verificarOrdenAbierta(porcion.ordenId());
        if (tipo == TipoPaso.ACEPTACION && !operacionId.equals(salida)) {
            throw new ConflictException("La aceptación requiere la operación de consolidación designada.");
        }
        UUID pasoId = UUID.randomUUID();
        var registradoEn = jdbc.queryForObject("""
                INSERT INTO pasos_porcion_lote
                    (id, porcion_id, orden_id, operacion_id, operacion_catalogo_id, clave_operacion, tipo, responsable_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING registrado_en
                """, OffsetDateTime.class, pasoId, id, porcion.ordenId(), operacionId, catalogo, clave,
                tipo.name(), responsable);
        if (tipo == TipoPaso.ACEPTACION) {
            cambiarEstado(id, "ACEPTADA");
        } else if (tipo == TipoPaso.DESCARTE) {
            cambiarEstado(id, "DESCARTADA");
        }
        return new Paso(pasoId, id, operacionId, tipo, responsable, registradoEn);
    }

    private UUID verificarOrdenAbierta(UUID ordenId) {
        UUID salida = jdbc.queryForObject("""
                SELECT operacion_consolidacion_id FROM ordenes_produccion WHERE id = ? FOR UPDATE
                """, UUID.class, ordenId);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM reportes_avance_orden WHERE orden_id = ? AND resultado_final)
                """, Boolean.class, ordenId))) {
            throw new ConflictException("La orden tiene un resultado global confirmado. El cambio requiere una corrección.");
        }
        return salida;
    }

    private void verificarActiva(Porcion porcion) {
        if (!"ACTIVA".equals(porcion.estado())) {
            throw new ConflictException("La porción ya fue dividida o tiene un resultado definitivo.");
        }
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
                    rs.getBigDecimal("cantidad"), rs.getString("unidad"), rs.getString("estado"),
                    rs.getObject("registro_produccion_id", UUID.class));
        }, id).stream().findFirst().orElseThrow(() -> new ResourceNotFoundException(id));
    }

    private Porcion insertar(UUID lote, UUID origen, UUID orden, UUID padre, BigDecimal cantidad, String unidad,
                             UUID registroId) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO porciones_lote
                    (id, lote_id, origen_id, orden_id, padre_id, cantidad, unidad, registro_produccion_id,
                     origen_catalogo_id, estado)
                SELECT ?, ?, op.id, ?, ?, ?, ?, ?, op.operacion_producto_id, 'ACTIVA'
                FROM operaciones_orden op WHERE op.id = ?
                """, id, lote, orden, padre, cantidad, unidad, registroId, origen);
        return new Porcion(id, lote, padre, origen, orden, cantidad, unidad, "ACTIVA", registroId);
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
    private record Raiz(UUID id, UUID registroId) {}
    public record Traza(Porcion porcion, List<Paso> pasos) {}
    public record Porcion(UUID id, UUID loteId, UUID porcionPadreId, UUID operacionOrigenId,
                          UUID ordenId, BigDecimal cantidad, String unidad, String estado, UUID registroProduccionId) {}
    public record Paso(UUID id, UUID porcionId, UUID operacionOrdenId, TipoPaso tipo,
                       UUID responsableId, OffsetDateTime registradoEn) {}
    public enum TipoPaso { PROCESO, REPROCESO, ACEPTACION, DESCARTE }
}
