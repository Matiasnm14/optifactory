package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Set;
import java.util.UUID;

public interface OrdenProduccionRepository extends JpaRepository<OrdenProduccion, UUID>,
        JpaSpecificationExecutor<OrdenProduccion> {

    @Override
    @EntityGraph(attributePaths = {"version.producto", "linea"})
    Page<OrdenProduccion> findAll(Specification<OrdenProduccion> especificacion, Pageable pageable);

    @Query(value = "select nextval('ordenes_produccion_codigo_seq')", nativeQuery = true)
    long siguienteNumeroCodigo();

    boolean existsByLinea_Id(UUID lineaId);

    boolean existsByVersion_Id(UUID versionId);

    static Specification<OrdenProduccion> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            return raiz.get("area").get("id").in(areas);
        };
    }
}
