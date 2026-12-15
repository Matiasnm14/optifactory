package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Area;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface AreaRepository extends JpaRepository<Area, UUID>, JpaSpecificationExecutor<Area> {

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<Area> findLockedById(UUID id);

    static Specification<Area> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            return raiz.get("id").in(areas);
        };
    }
}
