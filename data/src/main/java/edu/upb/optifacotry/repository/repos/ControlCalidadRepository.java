package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.ControlCalidad;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface ControlCalidadRepository extends JpaRepository<ControlCalidad, UUID> {

    @Query("""
            select control from ControlCalidad control left join control.operacion operacion
            where (operacion.id is null and control.version.id = :versionId)
               or (operacion.id is not null and (:versionId is null or operacion.version.id = :versionId)
                   and ((:porLote = true and operacion.id = :operacionId)
                     or (:porLote = false and exists (select 1 from OperacionOrden programada
                         where programada.orden.id = :ordenId and programada.operacionProducto.id = operacion.id))))
            """)
    List<ControlCalidad> findAplicables(UUID versionId, UUID ordenId, boolean porLote, UUID operacionId);
}
