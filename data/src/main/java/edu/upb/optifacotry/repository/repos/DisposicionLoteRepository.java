package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.DisposicionLote;
import edu.upb.optifacotry.repository.entity.Lote;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface DisposicionLoteRepository extends JpaRepository<DisposicionLote, UUID>,
        JpaSpecificationExecutor<DisposicionLote> {

    Optional<DisposicionLote> findByClaveOperacion(UUID claveOperacion);
    boolean existsByMovimiento_Id(UUID movimientoId);
    boolean existsByMovimiento_IdAndClaveOperacionIsNotNull(UUID movimientoId);
    boolean existsByOperacionOrden_IdAndDecision(UUID operacionOrdenId, String decision);

    static Specification<DisposicionLote> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            Join<?, Lote> lote = raiz.join("bloqueo", JoinType.LEFT).join("lote", JoinType.LEFT);
            return LoteRepository.visibleDesde(lote, areas, criterios);
        };
    }
}
