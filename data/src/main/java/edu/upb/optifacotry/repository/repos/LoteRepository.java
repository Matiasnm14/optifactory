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
import org.springframework.data.jpa.repository.Query;

import java.util.Set;
import java.util.UUID;

public interface LoteRepository extends JpaRepository<Lote, UUID>, JpaSpecificationExecutor<Lote> {

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM lotes l WHERE l.operacion_origen_id = :operacionId
                AND (EXISTS (SELECT 1 FROM movimientos_inventario m WHERE m.lote_id = l.id)
                  OR EXISTS (SELECT 1 FROM bloqueos_lote b WHERE b.lote_id = l.id))
            )
            """, nativeQuery = true)
    boolean existeHistorialDeOperacionOrigen(UUID operacionId);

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
