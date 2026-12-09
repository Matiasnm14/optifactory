package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.MuestraInspeccion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MuestraInspeccionRepository extends JpaRepository<MuestraInspeccion, UUID> {

    Optional<MuestraInspeccion> findByIdAndInspeccion_Id(UUID id, UUID inspeccionId);

    List<MuestraInspeccion> findByInspeccion_IdOrderByNumero(UUID inspeccionId);

    boolean existsByInspeccion_IdAndNumero(UUID inspeccionId, int numero);

    boolean existsByInspeccion_IdAndNumeroGreaterThan(UUID inspeccionId, int numero);
}
