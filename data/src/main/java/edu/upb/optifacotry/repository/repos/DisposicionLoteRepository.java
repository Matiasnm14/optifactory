package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.DisposicionLote;
import edu.upb.optifacotry.repository.entity.Lote;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface DisposicionLoteRepository extends JpaRepository<DisposicionLote, UUID>,
        JpaSpecificationExecutor<DisposicionLote> {

    Optional<DisposicionLote> findByClaveOperacion(UUID claveOperacion);
    boolean existsByMovimiento_Id(UUID movimientoId);
    boolean existsByMovimiento_IdAndClaveOperacionIsNotNull(UUID movimientoId);
    boolean existsByOperacionOrden_IdAndDecision(UUID operacionOrdenId, String decision);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM saldos_reproceso_lote s
                JOIN disposiciones_lote d ON d.id = s.id
                JOIN operaciones_orden op ON op.id = d.operacion_orden_id
                JOIN ordenes_produccion o ON o.id = op.orden_id
                JOIN bloqueos_lote b ON b.id = s.bloqueo_id
                JOIN lotes l ON l.id = b.lote_id
                WHERE op.operacion_producto_id = :operacionId AND l.articulo_id = :articuloId
                  AND (s.disponible > 0 OR (s.consumida > 0 AND o.estado IN ('EN_PRODUCCION', 'PAUSADA')))
            )
            """, nativeQuery = true)
    boolean existeReprocesoQueRequiereMaterial(UUID operacionId, UUID articuloId);

    static Specification<DisposicionLote> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            Join<?, Lote> lote = raiz.join("bloqueo", JoinType.LEFT).join("lote", JoinType.LEFT);
            return LoteRepository.visibleDesde(lote, areas, criterios);
        };
    }
}
