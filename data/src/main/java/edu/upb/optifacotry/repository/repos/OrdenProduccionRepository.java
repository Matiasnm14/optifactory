package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface OrdenProduccionRepository extends JpaRepository<OrdenProduccion, UUID>,
        JpaSpecificationExecutor<OrdenProduccion> {

    @Query("""
            select o from OrdenProduccion o
            where o.linea.id in :lineas and o.estado in ('EN_PRODUCCION', 'PAUSADA')
            order by o.codigo, o.id
            """)
    List<OrdenProduccion> buscarActivasDeLineas(Set<UUID> lineas);

    static Specification<OrdenProduccion> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var linea = raiz.join("linea", JoinType.LEFT);
            var areaLinea = linea.join("area", JoinType.LEFT);
            return areaLinea.get("id").in(areas);
        };
    }
}
