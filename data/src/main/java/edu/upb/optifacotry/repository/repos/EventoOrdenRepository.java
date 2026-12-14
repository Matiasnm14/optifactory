package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.EventoOrden;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EventoOrdenRepository extends JpaRepository<EventoOrden, UUID>, JpaSpecificationExecutor<EventoOrden> {

    boolean existsByOrden_IdAndTipoIn(UUID ordenId, List<String> tipos);

    @EntityGraph(attributePaths = "responsable")
    Page<EventoOrden> findByOrden_IdAndTipoIn(UUID ordenId, List<String> tipos, Pageable pageable);

    long countByOrden_IdAndTipoIn(UUID ordenId, List<String> tipos);

    Optional<EventoOrden> findFirstByOrden_IdAndTipoOrderByOcurridoEnDescIdDesc(UUID ordenId, String tipo);

    // El inicio es el primero; la pausa y la reanudación interesan por su ocurrencia más reciente.
    @Query(value = """
            SELECT DISTINCT ON (e.tipo) e.*
            FROM eventos_orden e
            WHERE e.orden_id = :ordenId AND e.ocurrido_en IS NOT NULL
              AND e.tipo IN ('INICIAR', 'PAUSAR', 'REANUDAR')
            ORDER BY e.tipo,
                     CASE WHEN e.tipo = 'INICIAR' THEN e.ocurrido_en END ASC,
                     e.ocurrido_en DESC, e.id DESC
            """, nativeQuery = true)
    List<EventoOrden> fechasDeEjecucion(UUID ordenId);

    static Specification<EventoOrden> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var orden = raiz.join("orden", JoinType.LEFT);
            var lineaOrden = orden.join("linea", JoinType.LEFT);
            var areaLineaOrden = lineaOrden.join("area", JoinType.LEFT);
            return areaLineaOrden.get("id").in(areas);
        };
    }
}
