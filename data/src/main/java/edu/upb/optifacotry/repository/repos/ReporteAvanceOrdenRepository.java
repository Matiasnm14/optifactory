package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.ReporteAvanceOrden;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface ReporteAvanceOrdenRepository extends JpaRepository<ReporteAvanceOrden, UUID> {
    Optional<ReporteAvanceOrden> findFirstByOrdenIdOrderByRevisionDesc(UUID ordenId);

    Optional<ReporteAvanceOrden> findByOrdenIdAndClaveOperacion(UUID ordenId, UUID claveOperacion);

    boolean existsByOrdenId(UUID ordenId);

    boolean existsByOrdenIdAndResultadoFinalTrue(UUID ordenId);

    @Query("""
            select case when count(r) > 0 then true else false end
            from ReporteAvanceOrden r join OrdenProduccion o on o.id = r.ordenId
            where o.version.id = :versionId
            """)
    boolean existsByVersionId(UUID versionId);

    @Query("""
            select case when count(r) > 0 then true else false end
            from ReporteAvanceOrden r join OrdenProduccion o on o.id = r.ordenId
            where o.version.producto.id = :productoId
            """)
    boolean existsByProductoId(UUID productoId);

    boolean existsByOperacionOrdenId(UUID operacionOrdenId);

    boolean existsByLineaId(UUID lineaId);

    Page<ReporteAvanceOrden> findByOrdenId(UUID ordenId, Pageable pageable);
}
