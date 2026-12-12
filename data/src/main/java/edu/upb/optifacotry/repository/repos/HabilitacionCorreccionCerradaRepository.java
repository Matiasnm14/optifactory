package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.HabilitacionCorreccionCerrada;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;
import java.util.UUID;

public interface HabilitacionCorreccionCerradaRepository
        extends JpaRepository<HabilitacionCorreccionCerrada, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<HabilitacionCorreccionCerrada> findByUsuarioIdAndAreaIdAndRetiradaEnIsNull(UUID usuarioId, UUID areaId);
}
