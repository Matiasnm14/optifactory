package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.EstimacionReparacion;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface EstimacionReparacionRepository extends JpaRepository<EstimacionReparacion, UUID>,
        JpaSpecificationExecutor<EstimacionReparacion> {

    Optional<EstimacionReparacion> findFirstByIntervencion_IdOrderByRevisionDesc(UUID intervencionId);

    static Specification<EstimacionReparacion> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> IntervencionRepository.visiblesDesde(
                raiz.join("intervencion", JoinType.INNER), areas, criterios);
    }
}
