package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Capacitacion;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;
import java.util.UUID;

public interface CapacitacionRepository extends JpaRepository<Capacitacion, UUID> {

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<Capacitacion> findLockedById(UUID id);
}
