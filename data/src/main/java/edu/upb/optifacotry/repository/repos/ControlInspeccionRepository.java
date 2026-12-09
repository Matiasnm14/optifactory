package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.ControlInspeccion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ControlInspeccionRepository extends JpaRepository<ControlInspeccion, UUID> {

    List<ControlInspeccion> findByInspeccion_IdOrderByNombreAscIdAsc(UUID inspeccionId);

    Optional<ControlInspeccion> findByInspeccion_IdAndControl_Id(UUID inspeccionId, UUID controlId);
}
