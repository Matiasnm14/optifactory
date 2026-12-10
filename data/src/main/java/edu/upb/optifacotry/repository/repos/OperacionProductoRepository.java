package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.OperacionProducto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OperacionProductoRepository extends JpaRepository<OperacionProducto, UUID> {

    boolean existsByVersion_Id(UUID versionId);

    Page<OperacionProducto> findByVersion_Id(UUID versionId, Pageable pageable);
}
