package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.AuditoriaCambio;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AuditoriaCambioRepository extends JpaRepository<AuditoriaCambio, UUID> {

    List<AuditoriaCambio> findByEntidadAndRegistroIdInOrderByOcurridoEnAscIdAsc(String entidad, Collection<UUID> ids);
}
