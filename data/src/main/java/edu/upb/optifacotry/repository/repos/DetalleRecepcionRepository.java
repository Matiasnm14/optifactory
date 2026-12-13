package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.DetalleRecepcion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface DetalleRecepcionRepository
        extends JpaRepository<DetalleRecepcion, UUID>, JpaSpecificationExecutor<DetalleRecepcion> {
    boolean existsByArticulo_Id(UUID articuloId);
    boolean existsByLote_Id(UUID loteId);
    boolean existsByLote_IdAndRecepcion_Area_IdIsNotNullAndRecepcion_Area_IdNot(UUID loteId, UUID areaId);

    @Query("select distinct d.lote.id from DetalleRecepcion d where d.recepcion.id = :id and d.lote is not null order by d.lote.id")
    java.util.List<UUID> lotesDeRecepcion(UUID id);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1
                FROM detalles_recepcion d
                JOIN lotes l ON l.id = d.lote_id
                LEFT JOIN operaciones_orden op ON op.id = l.operacion_origen_id
                LEFT JOIN ordenes_produccion o ON o.id = op.orden_id
                WHERE d.recepcion_id = :recepcionId
                  AND coalesce(o.area_id, l.area_id) <> :areaId
            )
            """, nativeQuery = true)
    boolean existeLoteConOtraArea(UUID recepcionId, UUID areaId);

    java.util.Optional<DetalleRecepcion> findByRecepcion_IdAndClaveOperacion(UUID recepcionId, UUID claveOperacion);

    java.util.List<DetalleRecepcion> findByRecepcion_Area_IdAndRecepcion_Proveedor_IdAndRecepcion_ReferenciaCompraAndReferenciaLineaCompra(
            UUID area, UUID proveedor, String compra, String linea);
}
