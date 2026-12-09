package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Inspeccion;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Set;
import java.util.UUID;

public interface InspeccionRepository extends JpaRepository<Inspeccion, UUID>, JpaSpecificationExecutor<Inspeccion> {

    static Specification<Inspeccion> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> ambito(raiz, criterios, areas);
    }

    static Predicate ambito(From<?, Inspeccion> inspeccion, CriteriaBuilder criterios, Set<UUID> areas) {
        if (areas.isEmpty()) {
            return criterios.disjunction();
        }
        var orden = inspeccion.join("orden", JoinType.LEFT);
        var origenLote = inspeccion.join("lote", JoinType.LEFT).join("operacionOrigen", JoinType.LEFT)
                .join("orden", JoinType.LEFT);
        return AmbitoConsulta.visibles(criterios,
                AmbitoConsulta.area(orden.get("area").get("id"), areas),
                AmbitoConsulta.area(origenLote.get("area").get("id"), areas));
    }
}
