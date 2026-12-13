package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.VerificacionRetornoServicio;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface VerificacionRetornoServicioRepository extends JpaRepository<VerificacionRetornoServicio, UUID> {
    List<VerificacionRetornoServicio> findByRetorno_IdOrderById(UUID retornoId);
}
