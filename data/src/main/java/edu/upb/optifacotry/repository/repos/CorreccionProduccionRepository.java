package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.CorreccionProduccion;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface CorreccionProduccionRepository extends JpaRepository<CorreccionProduccion, UUID>,
        JpaSpecificationExecutor<CorreccionProduccion> {

    Optional<CorreccionProduccion> findByClaveOperacion(UUID claveOperacion);

    Optional<CorreccionProduccion> findFirstByRegistro_IdAndRevisionIsNotNullOrderByRevisionDesc(UUID registroId);

    Optional<CorreccionProduccion> findFirstByReporte_IdAndRevisionIsNotNullOrderByRevisionDesc(UUID reporteId);

    static Specification<CorreccionProduccion> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var registro = raiz.join("registro", JoinType.LEFT);
            var lineaRegistro = registro.join("linea", JoinType.LEFT);
            var areaLineaRegistro = lineaRegistro.join("area", JoinType.LEFT);
            var operacionOrdenRegistro = registro.join("operacionOrden", JoinType.LEFT);
            var ordenOperacionOrdenRegistro = operacionOrdenRegistro.join("orden", JoinType.LEFT);
            var lineaOrdenOperacionOrdenRegistro = ordenOperacionOrdenRegistro.join("linea", JoinType.LEFT);
            var areaLineaOrdenOperacionOrdenRegistro = lineaOrdenOperacionOrdenRegistro.join("area", JoinType.LEFT);
            var areaOrdenAvance = ordenOperacionOrdenRegistro.join("area", JoinType.LEFT).get("id");
            var areaOrdenReporte = raiz.join("reporte", JoinType.LEFT).join("orden", JoinType.LEFT)
                    .join("area", JoinType.LEFT).get("id");
            return criterios.or(
                    areaOrdenAvance.in(areas),
                    areaOrdenReporte.in(areas),
                    criterios.and(raiz.get("revision").isNull(), areaOrdenAvance.isNull(),
                            criterios.or(areaLineaRegistro.get("id").in(areas),
                                    areaLineaOrdenOperacionOrdenRegistro.get("id").in(areas))));
        };
    }
}
