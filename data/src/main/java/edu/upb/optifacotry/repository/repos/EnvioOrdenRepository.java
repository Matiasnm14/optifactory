package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.EnvioOrden;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface EnvioOrdenRepository extends JpaRepository<EnvioOrden, UUID>, JpaSpecificationExecutor<EnvioOrden> {

    List<EnvioOrden> findTop100ByMaquina_IdAndOrden_Area_IdInOrderByCreadoEnDescIdDesc(
            UUID maquinaId, Set<UUID> areas);

    static Specification<EnvioOrden> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var orden = raiz.join("orden", JoinType.LEFT);
            var lineaOrden = orden.join("linea", JoinType.LEFT);
            var areaLineaOrden = lineaOrden.join("area", JoinType.LEFT);
            return criterios.and(criterios.isNull(raiz.get("maquina")), areaLineaOrden.get("id").in(areas));
        };
    }
}
