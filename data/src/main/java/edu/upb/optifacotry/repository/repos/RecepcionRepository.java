package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Recepcion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface RecepcionRepository extends JpaRepository<Recepcion, UUID>, JpaSpecificationExecutor<Recepcion> {
}
