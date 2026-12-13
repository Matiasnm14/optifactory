package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.DetalleRecepcion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface DetalleRecepcionRepository
        extends JpaRepository<DetalleRecepcion, UUID>, JpaSpecificationExecutor<DetalleRecepcion> {
    boolean existsByArticulo_Id(UUID articuloId);

    java.util.Optional<DetalleRecepcion> findByRecepcion_IdAndClaveOperacion(UUID recepcionId, UUID claveOperacion);

    java.util.List<DetalleRecepcion> findByRecepcion_Area_IdAndRecepcion_Proveedor_IdAndRecepcion_ReferenciaCompraAndReferenciaLineaCompra(
            UUID area, UUID proveedor, String compra, String linea);
}
