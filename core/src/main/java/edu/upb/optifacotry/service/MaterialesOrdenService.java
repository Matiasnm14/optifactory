package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.UsoInventario;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

import static java.math.BigDecimal.ZERO;

@Service
public class MaterialesOrdenService {
    // Se verifica el cruce por lote antes de acumularlo por almacén. Una reserva sin lote
    // conserva su descuento al nivel de almacén y no se atribuye a un bloqueo concreto.
    private static final String SALDOS_CON_CRUCE = """
            saldos_lote AS (
                SELECT s.*, s.bloqueadas + s.bloqueo_global AS restringidas,
                       CASE WHEN NOT :paraProgramacion THEN s.cruce
                            WHEN s.cruce_recepcion_incierto OR s.existentes IS NULL OR s.existentes < 0
                                OR s.reservadas IS NULL OR s.bloqueadas + s.bloqueo_global IS NULL THEN NULL
                            WHEN least(s.reservadas, s.bloqueadas + s.bloqueo_global) = 0 AND s.cruce = 0 THEN 0
                            WHEN greatest(s.cruce, s.reservadas + s.bloqueadas + s.bloqueo_global - s.existentes)
                                = least(s.reservadas, s.bloqueadas + s.bloqueo_global)
                            THEN least(s.reservadas, s.bloqueadas + s.bloqueo_global) END cruce_verificado
                FROM saldo_inventario_calidad(:articulo, NULL, NULL, :uso, NULL, NULL, 0) s
            ), saldos AS (
                SELECT s.*, CASE WHEN count(*) OVER almacen = count(cruce_verificado) OVER almacen
                                  THEN s.cruce_global + sum(cruce_verificado - cruce) OVER almacen END cruce_verificado_global,
                       max(s.reservadas) FILTER (WHERE s.lote_id IS NULL) OVER almacen AS sin_asignar
                FROM saldos_lote s
                WINDOW almacen AS (PARTITION BY s.almacen_id)
            )
            """;
    private final NamedParameterJdbcTemplate jdbc;
    private final PermisosService permisos;
    private final HorarioPlanta horario;

    public MaterialesOrdenService(NamedParameterJdbcTemplate jdbc, PermisosService permisos, HorarioPlanta horario) {
        this.jdbc = jdbc;
        this.horario = horario;
        this.permisos = permisos;
    }

    public record Opcion(UUID almacenId, String almacen, UUID loteId, String lote, BigDecimal disponible) {}
    public record Material(UUID articuloId, String codigo, String nombre, String unidad, BigDecimal requerida,
                           BigDecimal reservada, BigDecimal coberturaUtilizable, BigDecimal porLiberar,
                           LocalDate vigenciaRequerida, BigDecimal pendiente, BigDecimal disponible, BigDecimal faltante,
                           List<Opcion> opciones) {}
    record Demanda(UUID articulo, String codigo, String nombre, String unidad, BigDecimal requerida, BigDecimal reservada,
                   BigDecimal porLiberar, LocalDate vigencia) {
        BigDecimal coberturaUtilizable() {
            return reservada == null ? null : reservada.subtract(porLiberar);
        }

        BigDecimal pendiente() {
            return requerida == null || reservada == null ? null : requerida.subtract(coberturaUtilizable()).max(ZERO);
        }
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Material> consultar(UUID orden) {
        var areas = permisos.actorActual().areas();
        if (areas.isEmpty()) throw new ResourceNotFoundException(orden);
        var fines = jdbc.query("""
                SELECT fin_programado FROM ordenes_produccion WHERE id=:orden AND area_id IN (:areas)
                """, Map.of("orden", orden, "areas", areas), (r, i) -> r.getObject(1, OffsetDateTime.class));
        if (fines.isEmpty()) throw new ResourceNotFoundException(orden);
        var fin = fines.getFirst();
        return demandas(orden, fin == null ? null : fin.toInstant()).stream().map(d -> calcular(d, areas, null)).toList();
    }

    List<Material> paraProgramacion(UUID orden, Instant fin) {
        var areas = permisos.actorActual().areas();
        return demandas(orden, fin).stream().map(d -> calcular(d, areas, orden)).toList();
    }

    List<Demanda> demandas(UUID orden, Instant fin) {
        var vigencia = horario.vigenciaParaReserva(fin);
        return jdbc.query("""
                WITH requeridos AS (
                    SELECT m.articulo_id,
                           CASE WHEN bool_and(coalesce(m.cantidad_por_unidad > 0 AND m.cantidad_por_unidad < 'Infinity'
                                  AND o.cantidad_objetivo > 0 AND o.cantidad_objetivo < 'Infinity', false))
                                THEN sum(m.cantidad_por_unidad * o.cantidad_objetivo) END requerida
                    FROM ordenes_produccion o
                    JOIN operaciones_producto p ON p.version_id=o.version_id OR (o.version_id IS NULL AND EXISTS (
                        SELECT FROM operaciones_orden oo WHERE oo.orden_id=o.id AND oo.operacion_producto_id=p.id))
                    JOIN materiales_requeridos m ON m.operacion_id=p.id
                    WHERE o.id=:orden GROUP BY m.articulo_id
                ), vigentes AS (
                    SELECT rm.articulo_id,
                           CASE WHEN bool_and(coalesce(rm.cantidad > 0 AND rm.cantidad < 'Infinity', false))
                                THEN sum(rm.cantidad) END reservada,
                           coalesce(sum(rm.cantidad) FILTER (WHERE l.vencimiento < :vigencia), 0) por_liberar
                    FROM reservas_materiales rm LEFT JOIN lotes l ON l.id=rm.lote_id
                    WHERE rm.orden_id=:orden
                      AND upper(btrim(coalesce(rm.estado,''))) NOT IN ('LIBERADA','CANCELADA','CONSUMIDA')
                    GROUP BY rm.articulo_id
                )
                SELECT a.id, a.codigo, a.nombre, a.unidad, r.requerida,
                       CASE WHEN v.articulo_id IS NULL THEN 0 ELSE v.reservada END reservada,
                       CASE WHEN v.articulo_id IS NULL THEN 0 WHEN v.reservada IS NOT NULL THEN v.por_liberar END por_liberar
                FROM requeridos r JOIN articulos a ON a.id=r.articulo_id
                LEFT JOIN vigentes v ON v.articulo_id=a.id ORDER BY a.nombre, a.id
                """, Map.of("orden", orden, "vigencia", vigencia), (r, i) -> new Demanda(r.getObject(1, UUID.class),
                r.getString(2), r.getString(3), r.getString(4), r.getBigDecimal(5), r.getBigDecimal(6),
                r.getBigDecimal(7), vigencia));
    }

    private Material calcular(Demanda d, Set<UUID> areas, UUID orden) {
        boolean exigirSaldoRegistrado = orden != null;
        var saldos = saldos(d, areas, exigirSaldoRegistrado);
        boolean saldoVerificado = saldos.verificado && (!exigirSaldoRegistrado || !saldos.porAlmacen.isEmpty());
        var disponible = saldoVerificado ? saldos.porAlmacen.values().stream().reduce(ZERO, BigDecimal::add) : null;
        var cobertura = orden == null ? d.coberturaUtilizable() : coberturaParaProduccion(orden, d, areas);
        var pendiente = d.requerida == null || cobertura == null ? null : d.requerida.subtract(cobertura).max(ZERO);
        var faltante = exigirSaldoRegistrado && pendiente != null && pendiente.signum() == 0 ? ZERO
                : pendiente == null || disponible == null ? null : pendiente.subtract(disponible).max(ZERO);
        return new Material(d.articulo, d.codigo, d.nombre, d.unidad, d.requerida, d.reservada, cobertura,
                d.porLiberar, d.vigencia, pendiente, disponible, faltante, saldos.opciones);
    }

    record Saldos(boolean verificado, Map<UUID, BigDecimal> porAlmacen, List<Opcion> opciones) {
        BigDecimal disponible(UUID almacen, UUID lote) {
            if (lote == null) return porAlmacen.getOrDefault(almacen, ZERO);
            return opciones.stream().filter(o -> almacen.equals(o.almacenId) && lote.equals(o.loteId))
                    .map(Opcion::disponible).findFirst().orElse(ZERO);
        }
    }

    private BigDecimal coberturaParaProduccion(UUID orden, Demanda demanda, Set<UUID> areas) {
        if (demanda.reservada == null || demanda.reservada.signum() == 0) {
            return demanda.reservada;
        }
        // Se agrupan las reservas propias antes de recuperar su cobertura. Así un bloqueo
        // parcial se descuenta una sola vez aunque la orden tenga varias reservas en el lote.
        return jdbc.queryForObject("WITH " + SALDOS_CON_CRUCE + """
                , propias AS (
                    SELECT r.almacen_id, r.lote_id, sum(r.cantidad) cantidad,
                           sum(coalesce(b.cruce, 0)) cruce
                    FROM reservas_materiales r
                    LEFT JOIN LATERAL (
                        SELECT sum(cantidad_restringida_calidad(usos, 'CONSUMO_PRODUCCION', vigente, cantidad_asignada)) cruce
                        FROM saldos_bloqueo_lote
                        WHERE reserva_id = r.id AND almacen_id = r.almacen_id AND lote_id = r.lote_id
                    ) b ON true
                    WHERE r.orden_id = :orden AND r.articulo_id = :articulo
                      AND upper(btrim(coalesce(r.estado,''))) NOT IN ('LIBERADA','CANCELADA','CONSUMIDA')
                    GROUP BY r.almacen_id, r.lote_id
                ), partidas AS (
                    SELECT s.almacen_id, s.lote_id, a.requiere_lote,
                           greatest(coalesce(p.cantidad, 0) - coalesce(c.minimo, 0), 0) propia,
                           s.reservadas,
                           s.existentes - s.reservadas - s.restringidas + s.cruce_verificado libre,
                           s.existentes_global - s.reservadas_global - s.bloqueadas_global + s.cruce_verificado_global libre_global,
                           CASE WHEN a.requiere_lote AND s.lote_id IS NULL THEN false
                                ELSE s.cruce_verificado IS NULL OR coalesce(c.minimo <> c.maximo, false) END incierta
                    FROM saldos s
                    JOIN almacenes al ON al.id = s.almacen_id AND al.activo
                    JOIN articulos a ON a.id = s.articulo_id AND a.activo
                    LEFT JOIN lotes l ON l.id = s.lote_id
                    LEFT JOIN operaciones_orden op ON op.id = l.operacion_origen_id
                    LEFT JOIN ordenes_produccion origen ON origen.id = op.orden_id
                    LEFT JOIN propias p ON p.almacen_id = s.almacen_id AND p.lote_id IS NOT DISTINCT FROM s.lote_id
                    -- El cruce total puede ser exacto aunque no se sepa a qué orden corresponde.
                    LEFT JOIN LATERAL (
                        SELECT greatest(p.cruce, s.cruce_verificado - (s.reservadas - p.cantidad)) minimo,
                               least(p.cantidad, s.cruce_verificado - (s.cruce - p.cruce)) maximo
                        WHERE p.cantidad IS NOT NULL AND s.cruce_verificado IS NOT NULL
                    ) c ON true
                    WHERE s.lote_id IS NULL OR (a.requiere_lote AND l.articulo_id = a.id
                      AND (l.vencimiento IS NULL OR l.vencimiento >= :vigencia)
                      AND (CASE WHEN l.operacion_origen_id IS NULL THEN l.area_id ELSE origen.area_id END) IN (:areas))
                ), almacenes_con_reservas AS (
                    SELECT almacen_id, sum(propia) propia,
                           CASE WHEN bool_or(incierta) OR max(libre_global) IS NULL THEN NULL
                                ELSE least(greatest(sum(propia) + max(libre_global), 0),
                                    sum(CASE WHEN requiere_lote AND lote_id IS NULL THEN 0
                                             ELSE least(propia, greatest(libre + propia, 0)) END)
                                    + least(coalesce(sum(propia) FILTER (WHERE requiere_lote AND lote_id IS NULL), 0),
                                        greatest(coalesce(sum(greatest(libre, 0)) FILTER (WHERE lote_id IS NOT NULL), 0)
                                            - coalesce(sum(reservadas - propia) FILTER (WHERE requiere_lote AND lote_id IS NULL), 0), 0)))
                           END cobertura
                    FROM partidas GROUP BY almacen_id HAVING sum(propia) > 0
                )
                SELECT CASE WHEN count(*) = count(cobertura) THEN coalesce(sum(cobertura), 0) END
                FROM almacenes_con_reservas
                """, Map.of("orden", orden, "articulo", demanda.articulo, "vigencia", demanda.vigencia, "areas", areas,
                "paraProgramacion", true, "uso", UsoInventario.CONSUMO_PRODUCCION.name()),
                BigDecimal.class);
    }

    private record Partida(Opcion opcion, BigDecimal global, BigDecimal sinAsignar, boolean vencido) {}

    Saldos saldos(Demanda d, Set<UUID> areas) {
        return saldos(d, areas, false);
    }

    private Saldos saldos(Demanda d, Set<UUID> areas, boolean paraProgramacion) {
        var uso = paraProgramacion ? UsoInventario.CONSUMO_PRODUCCION : UsoInventario.RESERVA;
        var partidas = jdbc.query("WITH " + SALDOS_CON_CRUCE + """
                SELECT s.*, al.nombre almacen, l.codigo lote,
                       CASE WHEN a.requiere_lote THEN coalesce(s.sin_asignar, 0) ELSE 0 END sin_lote,
                       coalesce(l.vencimiento < :vigencia, false) vencido
                FROM saldos s
                JOIN almacenes al ON al.id=s.almacen_id AND al.activo
                JOIN articulos a ON a.id=s.articulo_id AND a.activo
                LEFT JOIN lotes l ON l.id=s.lote_id
                LEFT JOIN operaciones_orden op ON op.id=l.operacion_origen_id
                LEFT JOIN ordenes_produccion origen ON origen.id=op.orden_id
                WHERE (NOT a.requiere_lote AND s.lote_id IS NULL)
                   OR (a.requiere_lote AND l.articulo_id=a.id
                       AND (:paraProgramacion OR l.vencimiento IS NULL OR l.vencimiento >= :vigencia)
                       AND (CASE WHEN l.operacion_origen_id IS NULL THEN l.area_id ELSE origen.area_id END) IN (:areas))
                ORDER BY al.nombre, al.id, l.codigo, l.id
                """, Map.of("articulo", d.articulo, "areas", areas, "vigencia", d.vigencia,
                "paraProgramacion", paraProgramacion, "uso", uso.name()), (r, i) -> {
            if (r.getBoolean("vencido")) {
                return new Partida(new Opcion(r.getObject("almacen_id", UUID.class), r.getString("almacen"),
                        r.getObject("lote_id", UUID.class), r.getString("lote"), ZERO), ZERO, ZERO, true);
            }
            var local = SaldoInventarioCalidad.calcular(r.getBigDecimal("existentes"), r.getBigDecimal("reservadas"),
                    r.getBigDecimal("restringidas"), r.getBigDecimal("cruce_verificado"));
            var global = SaldoInventarioCalidad.calcular(r.getBigDecimal("existentes_global"), r.getBigDecimal("reservadas_global"),
                    r.getBigDecimal("bloqueadas_global"), r.getBigDecimal("cruce_verificado_global"));
            var opcion = new Opcion(r.getObject("almacen_id", UUID.class), r.getString("almacen"),
                    r.getObject("lote_id", UUID.class), r.getString("lote"), local == null ? null : local.disponibles());
            return new Partida(opcion, global == null ? null : global.disponibles(), r.getBigDecimal("sin_lote"), false);
        });
        var grupos = new LinkedHashMap<UUID, List<Partida>>();
        for (var p : partidas) grupos.computeIfAbsent(p.opcion.almacenId, k -> new ArrayList<>()).add(p);
        var opciones = new ArrayList<Opcion>();
        var totales = new HashMap<UUID, BigDecimal>();
        boolean verificado = true;
        for (var registro : grupos.values()) {
            var grupo = registro.stream().filter(p -> !p.vencido).toList();
            if (grupo.isEmpty()) {
                totales.put(registro.getFirst().opcion.almacenId, ZERO);
                continue;
            }
            var primera = grupo.getFirst();
            if (primera.global == null || grupo.stream().anyMatch(p -> p.opcion.disponible == null)) {
                verificado = false;
                continue;
            }
            // Un lote vencido no puede cubrir las reservas sin asignar. Descontarlas una vez
            // del conjunto elegible y aplicar el saldo global como segundo límite.
            var elegible = grupo.stream().map(p -> p.opcion.disponible).reduce(ZERO, BigDecimal::add);
            var limite = elegible.subtract(primera.sinAsignar).max(ZERO).min(primera.global);
            totales.put(primera.opcion.almacenId, limite);
            for (var p : grupo) {
                var o = p.opcion;
                var libre = o.disponible.min(limite);
                if (libre.signum() > 0) opciones.add(new Opcion(o.almacenId, o.almacen, o.loteId, o.lote, libre));
            }
        }
        return new Saldos(verificado, totales, opciones);
    }
}
