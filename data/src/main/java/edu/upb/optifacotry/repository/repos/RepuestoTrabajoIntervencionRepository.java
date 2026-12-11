package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.RepuestoTrabajoIntervencion;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface RepuestoTrabajoIntervencionRepository extends JpaRepository<RepuestoTrabajoIntervencion, UUID> {
    List<RepuestoTrabajoIntervencion> findByTrabajo_IdOrderById(UUID trabajoId);
    List<RepuestoTrabajoIntervencion> findByTrabajo_IdInOrderById(List<UUID> trabajoIds);
}
