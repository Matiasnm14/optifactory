package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Lote;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Set;
import java.util.UUID;

public interface LoteRepository extends JpaRepository<Lote, UUID>, JpaSpecificationExecutor<Lote> {

    static Specification<Lote> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> visibleDesde(raiz, areas, criterios);
    }

    static Predicate visibleDesde(From<?, Lote> lote, Set<UUID> areas, CriteriaBuilder criterios) {
        return areas.isEmpty() ? criterios.disjunction() : areaDe(lote, criterios).in(areas);
    }

    static Expression<UUID> areaDe(From<?, Lote> lote, CriteriaBuilder criterios) {
        var operacion = lote.join("operacionOrigen", JoinType.LEFT);
        var orden = operacion.join("orden", JoinType.LEFT);
        var areaOrigen = orden.join("area", JoinType.LEFT);
        return criterios.<UUID>selectCase().when(operacion.get("id").isNotNull(), areaOrigen.get("id"))
                .otherwise(lote.join("area", JoinType.LEFT).get("id"));
    }
}
