package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Lote;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Set;
import java.util.UUID;

public interface LoteRepository extends JpaRepository<Lote, UUID>, JpaSpecificationExecutor<Lote> {

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM lotes l WHERE l.operacion_origen_id = :operacionId
                AND (EXISTS (SELECT 1 FROM movimientos_inventario m WHERE m.lote_id = l.id)
                  OR EXISTS (SELECT 1 FROM bloqueos_lote b WHERE b.lote_id = l.id))
            )
            """, nativeQuery = true)
    boolean existeHistorialDeOperacionOrigen(UUID operacionId);

    interface Opcion {
        UUID getId();
        String getCodigo();
        boolean getDuplicado();
    }

    String FILTRO_SELECTOR = """
            FROM lotes l
            LEFT JOIN operaciones_orden op ON op.id = l.operacion_origen_id
            LEFT JOIN ordenes_produccion o ON o.id = op.orden_id
            WHERE (CASE WHEN l.operacion_origen_id IS NULL THEN l.area_id ELSE o.area_id END) IN (:areas)
              AND strpos(lower(coalesce(btrim(l.codigo, :espacios), '')), lower(btrim(:texto, :espacios))) > 0
            """;

    @Query(value = """
            SELECT l.id AS id, l.codigo AS codigo, count(*) OVER (PARTITION BY btrim(l.codigo, :espacios)) > 1 AS duplicado
            """ + FILTRO_SELECTOR + " ORDER BY btrim(l.codigo, :espacios), l.id",
            countQuery = "SELECT count(*) " + FILTRO_SELECTOR, nativeQuery = true)
    Page<Opcion> opciones(Set<UUID> areas, String texto, String espacios, Pageable pagina);

    static Specification<Lote> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> visibleDesde(raiz, areas, criterios);
    }

    static Predicate visibleDesde(From<?, Lote> lote, Set<UUID> areas, CriteriaBuilder criterios) {
        return areas.isEmpty() ? criterios.disjunction() : areaDe(lote, criterios).in(areas);
    }

    static Expression<UUID> areaDe(From<?, Lote> lote, CriteriaBuilder criterios) {
        var operacion = lote.join("operacionOrigen", JoinType.LEFT);
        var orden = operacion.join("orden", JoinType.LEFT);
        var areaOrigen = orden.join("area", JoinType.LEFT);
        return criterios.<UUID>selectCase().when(operacion.get("id").isNotNull(), areaOrigen.get("id"))
                .otherwise(lote.join("area", JoinType.LEFT).get("id"));
    }
}
