package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.CalidadLoteResponseDto;
import edu.upb.optifacotry.repository.dto.response.CalidadLoteResponseDto.Incidencia;
import edu.upb.optifacotry.repository.dto.response.CalidadLoteResponseDto.Inspeccion;
import edu.upb.optifacotry.repository.repos.AlertaRepository;
import edu.upb.optifacotry.repository.repos.BloqueoLoteRepository;
import edu.upb.optifacotry.repository.repos.InspeccionRepository;
import edu.upb.optifacotry.repository.repos.ParadaRepository;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;

@Component
class CalidadTrazabilidad {
    private static final Set<String> LECTURA_PARADAS = Set.of("OPERACION", "SUPERVISION_PRODUCCION",
            "MANTENIMIENTO", "RESPONSABLE_MANTENIMIENTO");

    private final InspeccionRepository inspecciones;
    private final BloqueoLoteRepository bloqueos;
    private final AlertaRepository alertas;
    private final ParadaRepository paradas;

    CalidadTrazabilidad(InspeccionRepository inspecciones, BloqueoLoteRepository bloqueos,
                        AlertaRepository alertas, ParadaRepository paradas) {
        this.inspecciones = inspecciones;
        this.bloqueos = bloqueos;
        this.alertas = alertas;
        this.paradas = paradas;
    }

    CalidadLoteResponseDto consultar(UUID lote, UUID orden, PermisosService.Actor actor) {
        var filtro = InspeccionRepository.visibles(actor.areas()).and(delLoteODeLaOrden(lote, orden));
        var controles = inspecciones.findAll(filtro, Sort.by("realizadaEn", "id")).stream()
                .map(i -> new Inspeccion(i.getId(), i.getLote() == null ? "ORDEN" : "LOTE",
                        i.getEstado(), i.getRealizadaEn(), i.getCantidadMuestras())).toList();

        var incidencias = new ArrayList<Incidencia>();
        bloqueos.findAll(BloqueoLoteRepository.visibles(actor.areas())
                        .and((r, q, cb) -> cb.equal(r.get("lote").get("id"), lote)))
                .forEach(b -> incidencias.add(new Incidencia(b.getId(), "LOTE", "BLOQUEO",
                        b.getMotivo(), b.getBloqueadoEn())));
        alertas.findAll(AlertaService.visibles(actor).and(delLoteODeLaOrden(lote, orden)))
                .forEach(a -> incidencias.add(new Incidencia(a.getId(), a.getLote() == null ? "ORDEN" : "LOTE",
                        "ALERTA", a.getOrigen(), a.getCreadaEn())));
        if (orden != null && actor.roles().stream().anyMatch(LECTURA_PARADAS::contains)) {
            paradas.findAll(ParadaRepository.visibles(actor.areas())
                            .and((r, q, cb) -> cb.equal(r.get("orden").get("id"), orden)))
                    .forEach(p -> incidencias.add(new Incidencia(p.getId(), "ORDEN", "PARADA",
                            p.getDescripcion(), p.getInicio())));
        }
        incidencias.sort(Comparator.comparing(Incidencia::fecha, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Incidencia::id));
        return new CalidadLoteResponseDto(controles, incidencias);
    }

    // Una referencia explícita a otro lote nunca se hereda por compartir orden.
    private static <T> Specification<T> delLoteODeLaOrden(UUID lote, UUID orden) {
        return (r, q, cb) -> {
            var propio = cb.equal(r.get("lote").get("id"), lote);
            if (orden == null) return cb.and(propio, cb.isNull(r.get("orden")));
            var mismaOrden = cb.equal(r.get("orden").get("id"), orden);
            return cb.or(cb.and(propio, cb.or(cb.isNull(r.get("orden")), mismaOrden)),
                    cb.and(cb.isNull(r.get("lote")), mismaOrden));
        };
    }
}
