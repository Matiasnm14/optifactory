package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.TrabajoIntervencion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface TrabajoIntervencionRepository extends JpaRepository<TrabajoIntervencion, UUID> {
    Optional<TrabajoIntervencion> findByIntervencion_IdAndClaveOperacion(UUID intervencionId, UUID claveOperacion);
    Page<TrabajoIntervencion> findByIntervencion_Id(UUID intervencionId, Pageable pageable);
    boolean existsByIntervencion_Id(UUID intervencionId);
}
