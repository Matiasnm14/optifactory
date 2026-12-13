package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.RetornoServicio;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface RetornoServicioRepository extends JpaRepository<RetornoServicio, UUID>,
        JpaSpecificationExecutor<RetornoServicio> {

    Optional<RetornoServicio> findFirstByIntervencion_IdAndRegistradoEnIsNotNullOrderByOrdenEvaluacionDesc(UUID intervencionId);

    static Specification<RetornoServicio> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> IntervencionRepository.visiblesDesde(
                raiz.join("intervencion", JoinType.INNER), areas, criterios);
    }
}
