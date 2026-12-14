package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.SolicitudReposicion;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Set;
import java.util.UUID;

public interface SolicitudReposicionRepository extends JpaRepository<SolicitudReposicion, UUID>,
        JpaSpecificationExecutor<SolicitudReposicion> {

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM materiales_requeridos m
                JOIN operaciones_producto p ON p.id = m.operacion_id
                WHERE m.articulo_id = :articulo AND (p.version_id = :version OR EXISTS (
                    SELECT 1 FROM operaciones_orden o
                    WHERE o.orden_id = :orden AND o.operacion_producto_id = p.id
                ))
            )
            """, nativeQuery = true)
    boolean requiereMaterial(UUID orden, UUID version, UUID articulo);

    static Specification<SolicitudReposicion> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var orden = raiz.join("orden", JoinType.LEFT);
            return criterios.or(orden.get("area").get("id").in(areas),
                    criterios.and(criterios.isNull(raiz.get("orden")), raiz.get("area").get("id").in(areas)));
        };
    }
}
