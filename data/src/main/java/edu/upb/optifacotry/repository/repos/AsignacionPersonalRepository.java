package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.AsignacionPersonal;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface AsignacionPersonalRepository extends JpaRepository<AsignacionPersonal, UUID>,
        JpaSpecificationExecutor<AsignacionPersonal> {

    @Query("""
            select a.persona.id as personaId, a.inicio as inicio, a.fin as fin,
                   linea.id as lineaId, op.id as operacionOrdenId, orden.id as ordenId
            from AsignacionPersonal a
            left join a.linea linea
            left join a.operacionOrden op
            left join op.orden orden
            where a.persona.id in :personas and a.inicio < :hasta and a.fin > :desde and a.inicio < a.fin
            order by a.inicio
            """)
    List<AsignacionIntervalo> buscarEnPeriodo(Set<UUID> personas, Instant desde, Instant hasta);

    interface AsignacionIntervalo {
        UUID getPersonaId();
        UUID getLineaId();
        UUID getOperacionOrdenId();
        UUID getOrdenId();
        Instant getInicio();
        Instant getFin();
    }

    static Specification<AsignacionPersonal> solapadas(UUID personaId, Instant desde, Instant hasta) {
        return (raiz, consulta, criterios) -> criterios.and(
                criterios.equal(raiz.get("persona").get("id"), personaId),
                criterios.lessThan(raiz.get("inicio"), hasta),
                criterios.greaterThan(raiz.get("fin"), desde),
                criterios.lessThan(raiz.<Instant>get("inicio"), raiz.<Instant>get("fin")));
    }

    static Specification<AsignacionPersonal> dotacionDeLinea(UUID lineaId, Instant desde, Instant hasta) {
        return (raiz, consulta, criterios) -> {
            var lineaRegistrada = raiz.join("linea", JoinType.LEFT).get("id");
            var tarea = raiz.join("operacionOrden", JoinType.LEFT);
            var lineaDeTarea = tarea.join("orden", JoinType.LEFT)
                    .join("linea", JoinType.LEFT).get("id");
            // La línea guardada en una asignación a tarea refleja el momento del registro.
            return criterios.and(
                    criterios.or(criterios.and(tarea.get("id").isNull(), criterios.equal(lineaRegistrada, lineaId)),
                            criterios.equal(lineaDeTarea, lineaId)),
                    criterios.isTrue(raiz.get("persona").get("activo")),
                    criterios.lessThan(raiz.get("inicio"), hasta),
                    criterios.greaterThan(raiz.get("fin"), desde),
                    criterios.lessThan(raiz.<Instant>get("inicio"), raiz.<Instant>get("fin")));
        };
    }

    static Specification<AsignacionPersonal> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var linea = raiz.join("linea", JoinType.LEFT);
            var areaLinea = linea.join("area", JoinType.LEFT);
            var operacionOrden = raiz.join("operacionOrden", JoinType.LEFT);
            var ordenOperacionOrden = operacionOrden.join("orden", JoinType.LEFT);
            var lineaOrdenOperacionOrden = ordenOperacionOrden.join("linea", JoinType.LEFT);
            var areaLineaOrdenOperacionOrden = lineaOrdenOperacionOrden.join("area", JoinType.LEFT);
            var persona = raiz.join("persona", JoinType.LEFT);
            var areaPersona = persona.join("area", JoinType.LEFT);
            var usuarioPersona = persona.join("usuario", JoinType.LEFT);
            return AmbitoConsulta.visibles(criterios,
                    AmbitoConsulta.area(areaLinea.get("id"), areas),
                    AmbitoConsulta.area(areaLineaOrdenOperacionOrden.get("id"), areas),
                    AmbitoConsulta.persona(criterios, areaPersona.get("id"), usuarioPersona.get("areasIds"), areas));
        };
    }
}
