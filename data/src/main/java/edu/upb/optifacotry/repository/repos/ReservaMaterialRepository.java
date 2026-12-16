package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.ReservaMaterial;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Set;
import java.util.Optional;
import java.util.UUID;

public interface ReservaMaterialRepository extends JpaRepository<ReservaMaterial, UUID>,
        JpaSpecificationExecutor<ReservaMaterial> {

    java.util.List<ReservaMaterial> findByOrden_IdAndEstadoIgnoreCaseOrderByIdAsc(UUID ordenId, String estado);

    @Query("select o.id from ReservaMaterial r join r.orden o where r.id = :id")
    Optional<UUID> ordenDeReserva(@Param("id") UUID id);

    static Specification<ReservaMaterial> pendientesDeOrden(UUID ordenId, Set<String> estadosCerrados) {
        return (raiz, consulta, criterios) -> criterios.and(
                criterios.equal(raiz.get("orden").get("id"), ordenId),
                criterios.upper(criterios.trim(criterios.coalesce(raiz.<String>get("estado"), "")))
                        .in(estadosCerrados).not());
    }

    static Specification<ReservaMaterial> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var orden = raiz.join("orden", JoinType.LEFT);
            Join<ReservaMaterial, Lote> lote = raiz.join("lote", JoinType.LEFT);
            return AmbitoConsulta.visibles(criterios,
                    AmbitoConsulta.area(orden.join("area", JoinType.LEFT).get("id"), areas),
                    AmbitoConsulta.area(LoteRepository.areaDe(lote, criterios), areas));
        };
    }
}
