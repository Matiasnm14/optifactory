package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface OrdenProduccionRepository extends JpaRepository<OrdenProduccion, UUID>,
        JpaSpecificationExecutor<OrdenProduccion> {

    @Query(value = "select nextval('ordenes_produccion_codigo_seq')", nativeQuery = true)
    long siguienteNumeroCodigo();

    boolean existsByLinea_Id(UUID lineaId);

    boolean existsByVersion_Id(UUID versionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select orden from OrdenProduccion orden where orden.id = :id and orden.area.id in :areas")
    Optional<OrdenProduccion> bloquearVisible(UUID id, Set<UUID> areas);

    static Specification<OrdenProduccion> ocupanLinea(UUID ordenExcluida, UUID areaId, UUID lineaId) {
        return (raiz, consulta, criterios) -> criterios.and(
                criterios.notEqual(raiz.get("id"), ordenExcluida),
                criterios.equal(raiz.get("area").get("id"), areaId),
                criterios.equal(raiz.get("linea").get("id"), lineaId),
                raiz.get("estado").in(List.of("PROGRAMADA", "EN_PRODUCCION", "PAUSADA")));
    }

    static Specification<OrdenProduccion> solapanProgramacion(Instant inicio, Instant fin) {
        return (raiz, consulta, criterios) -> {
            var desde = raiz.<Instant>get("inicioProgramado");
            var hasta = raiz.<Instant>get("finProgramado");
            return criterios.and(criterios.lessThan(desde, hasta),
                    criterios.lessThan(desde, fin), criterios.greaterThan(hasta, inicio));
        };
    }

    static Specification<OrdenProduccion> tienenProgramacionIncierta(Instant inicio, Instant fin) {
        return (raiz, consulta, criterios) -> {
            var desde = raiz.<Instant>get("inicioProgramado");
            var hasta = raiz.<Instant>get("finProgramado");
            return criterios.or(criterios.and(criterios.isNull(desde),
                            criterios.or(criterios.isNull(hasta), criterios.greaterThan(hasta, inicio))),
                    criterios.and(criterios.isNull(hasta), criterios.lessThan(desde, fin)),
                    criterios.greaterThanOrEqualTo(desde, hasta));
        };
    }

    static Specification<OrdenProduccion> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            return raiz.get("area").get("id").in(areas);
        };
    }
}
