package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.CapacitacionRequeridaLinea;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface CapacitacionRequeridaLineaRepository extends JpaRepository<CapacitacionRequeridaLinea, UUID>,
        JpaSpecificationExecutor<CapacitacionRequeridaLinea> {

    List<CapacitacionRequeridaLinea> findByLinea_IdOrderByIdAsc(UUID lineaId);

    @Query("select requisito.linea.id from CapacitacionRequeridaLinea requisito where requisito.id = :id")
    Optional<UUID> findLineaId(@Param("id") UUID id);

    static Specification<CapacitacionRequeridaLinea> visibles(Set<UUID> areas) {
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
