package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.BloqueoLote;
import edu.upb.optifacotry.repository.entity.Lote;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface BloqueoLoteRepository extends JpaRepository<BloqueoLote, UUID>, JpaSpecificationExecutor<BloqueoLote> {

    Optional<BloqueoLote> findByClaveOperacion(UUID claveOperacion);
    boolean existsByLote_Id(UUID loteId);
    boolean existsByReserva_Id(UUID reservaId);

    static Specification<BloqueoLote> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            Join<BloqueoLote, Lote> lote = raiz.join("lote", JoinType.LEFT);
            return LoteRepository.visibleDesde(lote, areas, criterios);
        };
    }
}
