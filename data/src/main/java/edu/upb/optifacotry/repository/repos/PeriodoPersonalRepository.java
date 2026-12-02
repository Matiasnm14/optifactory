package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.PeriodoPersonal;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface PeriodoPersonalRepository extends JpaRepository<PeriodoPersonal, UUID>,
        JpaSpecificationExecutor<PeriodoPersonal> {

    @Override
    @EntityGraph(attributePaths = "turno")
    List<PeriodoPersonal> findAll(Specification<PeriodoPersonal> filtro, Sort orden);

    static Specification<PeriodoPersonal> solapados(UUID personaId, Instant desde, Instant hasta) {
        return enIntervalo(desde, hasta).and(
                (raiz, consulta, criterios) -> criterios.equal(raiz.get("persona").get("id"), personaId));
    }

    static Specification<PeriodoPersonal> solapadosDePersonas(Set<UUID> personas, Instant desde, Instant hasta) {
        return enIntervalo(desde, hasta).and((raiz, consulta, criterios) -> raiz.get("persona").get("id").in(personas));
    }

    private static Specification<PeriodoPersonal> enIntervalo(Instant desde, Instant hasta) {
        return (raiz, consulta, criterios) -> criterios.and(criterios.lessThan(raiz.get("inicio"), hasta),
                criterios.greaterThan(raiz.get("fin"), desde));
    }

    static Specification<PeriodoPersonal> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var persona = raiz.join("persona", JoinType.LEFT);
            var areaPersona = persona.join("area", JoinType.LEFT);
            var usuarioPersona = persona.join("usuario", JoinType.LEFT);
            return AmbitoConsulta.visibles(criterios,
                    AmbitoConsulta.persona(criterios, areaPersona.get("id"), usuarioPersona.get("areasIds"), areas));
        };
    }
}
