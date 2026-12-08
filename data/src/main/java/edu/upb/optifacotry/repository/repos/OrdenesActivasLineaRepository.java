package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface OrdenesActivasLineaRepository extends Repository<OrdenProduccion, UUID> {

    @Query("""
            select o from OrdenProduccion o
            where o.linea.id in :lineas and o.estado in ('EN_PRODUCCION', 'PAUSADA')
            order by o.codigo, o.id
            """)
    List<OrdenProduccion> buscarActivasDeLineas(Set<UUID> lineas);
}
