package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.MaterialRequerido;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MaterialRequeridoRepository extends JpaRepository<MaterialRequerido, UUID> {

    Page<MaterialRequerido> findByOperacion_Id(UUID operacionId, Pageable pageable);
    boolean existsByOperacion_IdAndArticulo_IdAndIdNot(UUID operacionId, UUID articuloId, UUID materialId);

    @EntityGraph(attributePaths = {"articulo", "operacion"})
    List<MaterialRequerido> findByOperacion_Version_IdOrderByIdAsc(UUID versionId);
}
