package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.CalidadLoteResponseDto;
import edu.upb.optifacotry.repository.dto.response.CalidadLoteResponseDto.Incidencia;
import edu.upb.optifacotry.repository.dto.response.CalidadLoteResponseDto.Inspeccion;
import edu.upb.optifacotry.repository.repos.AlertaRepository;
import edu.upb.optifacotry.repository.repos.InspeccionRepository;
import edu.upb.optifacotry.repository.repos.ParadaRepository;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;

@Component
class CalidadTrazabilidad {
    private final PermisosService permisos;
    private final JdbcTemplate jdbc;
    private final InspeccionRepository inspecciones;
    private final AlertaRepository alertas;
    private final ParadaRepository paradas;

    CalidadTrazabilidad(InspeccionRepository inspecciones, JdbcTemplate jdbc, PermisosService permisos,
                        AlertaRepository alertas, ParadaRepository paradas) {
        this.inspecciones = inspecciones;
        this.jdbc = jdbc;
        this.permisos = permisos;
        this.alertas = alertas;
        this.paradas = paradas;
    }

    CalidadLoteResponseDto consultar(UUID lote, UUID orden, PermisosService.Actor actor) {
        var filtro = InspeccionRepository.visibles(actor.areas()).and(delLoteODeLaOrden(lote, orden));
        var controles = inspecciones.findAll(filtro, Sort.by("realizadaEn", "id")).stream()
                .map(i -> new Inspeccion(i.getId(), i.getLote() == null ? "ORDEN" : "LOTE",
                        i.getEstado(), i.getRealizadaEn(), i.getCantidadMuestras())).toList();

        // El servicio ya comprobó la visibilidad del lote en la misma transacción.
        var incidencias = new ArrayList<>(jdbc.query("""
                SELECT b.id, b.motivo, b.bloqueado_en, s.vigente, a.unidad
                FROM bloqueos_lote b LEFT JOIN saldos_bloqueo_lote s ON s.id = b.id
                LEFT JOIN articulos a ON a.id = s.articulo_id
                WHERE b.lote_id = ?
                """, (rs, n) -> {
            var cantidad = rs.getBigDecimal("vigente");
            String estado = cantidad == null ? "NO_VERIFICADO" : cantidad.signum() == 0 ? "LEVANTADO" : "VIGENTE";
            var fecha = rs.getTimestamp("bloqueado_en");
            return new Incidencia(rs.getObject("id", UUID.class), "LOTE", "BLOQUEO", rs.getString("motivo"),
                    fecha == null ? null : fecha.toInstant(), estado, cantidad, rs.getString("unidad"));
        }, lote));
        alertas.findAll(AlertaService.visibles(actor).and(delLoteODeLaOrden(lote, orden)))
                .forEach(a -> incidencias.add(new Incidencia(a.getId(), a.getLote() == null ? "ORDEN" : "LOTE",
                        "ALERTA", a.getOrigen(), a.getCreadaEn(), null, null, null)));
        if (orden != null && permisos.puedeConsultarParadas()) {
            paradas.findAll(ParadaRepository.visibles(actor.areas())
                            .and((r, q, cb) -> cb.equal(r.get("orden").get("id"), orden)))
                    .forEach(p -> incidencias.add(new Incidencia(p.getId(), "ORDEN", "PARADA",
                            p.getDescripcion(), p.getInicio(), null, null, null)));
        }
        incidencias.sort(Comparator.comparing(Incidencia::fecha, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Incidencia::id));
        return new CalidadLoteResponseDto(controles, incidencias);
    }

    // Una referencia explícita a otro lote nunca se hereda por compartir orden.
    private static <T> Specification<T> delLoteODeLaOrden(UUID lote, UUID orden) {
        return (r, q, cb) -> {
            var propio = cb.equal(r.get("lote").get("id"), lote);
            if (orden == null) return propio;
            var mismaOrden = cb.equal(r.get("orden").get("id"), orden);
            return cb.or(propio,
                    cb.and(cb.isNull(r.get("lote")), mismaOrden));
        };
    }
}
