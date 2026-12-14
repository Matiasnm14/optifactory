package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.DetalleRecepcion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface DetalleRecepcionRepository
        extends JpaRepository<DetalleRecepcion, UUID>, JpaSpecificationExecutor<DetalleRecepcion> {
    java.util.List<DetalleRecepcion> findByRecepcion_Id(UUID recepcionId);

    boolean existsByArticulo_Id(UUID articuloId);
    boolean existsByRecepcion_IdAndClaveOperacionIsNotNull(UUID recepcionId);
    boolean existsByLote_Id(UUID loteId);
    boolean existsByLote_IdAndRecepcion_Area_IdIsNotNullAndRecepcion_Area_IdNot(UUID loteId, UUID areaId);

    @Query(value = """
            SELECT lote_id FROM (
                SELECT d.lote_id FROM detalles_recepcion d WHERE d.recepcion_id = :id
                UNION
                SELECT m.lote_id FROM movimientos_inventario m
                JOIN detalles_recepcion d ON d.id = m.detalle_recepcion_id WHERE d.recepcion_id = :id
                UNION
                SELECT origen.lote_id FROM movimientos_inventario m
                JOIN detalles_recepcion d ON d.id = m.detalle_recepcion_id
                JOIN movimientos_inventario origen ON origen.id = m.movimiento_origen_id
                WHERE d.recepcion_id = :id
            ) referencias WHERE lote_id IS NOT NULL ORDER BY lote_id
            """, nativeQuery = true)
    java.util.List<UUID> lotesDeRecepcion(UUID id);

    @Query(value = """
            SELECT DISTINCT o.area_id FROM detalles_recepcion d
            JOIN movimientos_inventario m ON m.detalle_recepcion_id = d.id
            LEFT JOIN movimientos_inventario origen ON origen.id = m.movimiento_origen_id
            JOIN operaciones_orden op ON op.id IN (m.operacion_orden_id, origen.operacion_orden_id)
            JOIN ordenes_produccion o ON o.id = op.orden_id
            WHERE d.recepcion_id = :recepcionId AND o.area_id IS NOT NULL
            """, nativeQuery = true)
    java.util.List<UUID> areasDeOperacionesHistoricas(UUID recepcionId);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM detalles_recepcion d
                JOIN movimientos_inventario m ON m.detalle_recepcion_id = d.id
                LEFT JOIN movimientos_inventario origen ON origen.id = m.movimiento_origen_id
                WHERE d.recepcion_id = :recepcionId AND (m.intervencion_id IS NOT NULL OR origen.intervencion_id IS NOT NULL)
            )
            """, nativeQuery = true)
    boolean existenIntervencionesHistoricas(UUID recepcionId);

    java.util.Optional<DetalleRecepcion> findByRecepcion_IdAndClaveOperacion(UUID recepcionId, UUID claveOperacion);

    @Query(value = """
            SELECT d.* FROM detalles_recepcion d JOIN recepciones r ON r.id = d.recepcion_id
            WHERE r.area_id = :area AND r.proveedor_id = :proveedor
              AND md5(clave_referencia_recepcion(r.referencia_compra)) = md5(clave_referencia_recepcion(:compra))
              AND clave_referencia_recepcion(r.referencia_compra) = clave_referencia_recepcion(:compra)
              AND md5(clave_referencia_recepcion(d.referencia_linea_compra)) = md5(clave_referencia_recepcion(:linea))
              AND clave_referencia_recepcion(d.referencia_linea_compra) = clave_referencia_recepcion(:linea)
            """, nativeQuery = true)
    java.util.List<DetalleRecepcion> entregasDeCompra(UUID area, UUID proveedor, String compra, String linea);
}
