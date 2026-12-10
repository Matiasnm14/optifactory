package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.EstimacionReparacion;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface EstimacionReparacionRepository extends JpaRepository<EstimacionReparacion, UUID>,
        JpaSpecificationExecutor<EstimacionReparacion> {

    Optional<EstimacionReparacion> findFirstByIntervencion_IdOrderByRevisionDesc(UUID intervencionId);

    @Query("""
            select e from EstimacionReparacion e
            where e.intervencion.id in :ids and e.revision =
                (select max(ultima.revision) from EstimacionReparacion ultima where ultima.intervencion = e.intervencion)
            """)
    List<EstimacionReparacion> ultimasPorIntervencion(@Param("ids") List<UUID> ids);

    static Specification<EstimacionReparacion> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> IntervencionRepository.visiblesDesde(
                raiz.join("intervencion", JoinType.INNER), areas, criterios);
    }
}
