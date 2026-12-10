package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.Producto;
import edu.upb.optifacotry.repository.entity.VersionProducto;
import edu.upb.optifacotry.repository.repos.RegistroProduccionRepository;
import edu.upb.optifacotry.repository.repos.ReporteAvanceOrdenRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class CatalogoAvanceProduccion {

    private final EntidadesJpa entidades;
    private final RegistroProduccionRepository registros;
    private final ReporteAvanceOrdenRepository reportes;
    private final JdbcTemplate jdbc;

    CatalogoAvanceProduccion(EntidadesJpa entidades, RegistroProduccionRepository registros,
                            ReporteAvanceOrdenRepository reportes, JdbcTemplate jdbc) {
        this.entidades = entidades;
        this.registros = registros;
        this.reportes = reportes;
        this.jdbc = jdbc;
    }

    void verificarParaAlta(OperacionOrden operacion, OrdenProduccion orden) {
        var operacionProducto = operacion.getOperacionProducto();
        if (operacionProducto == null) {
            throw new ConflictException("La operación de la orden debe estar vinculada a una operación del producto.");
        }
        UUID versionId = entidades.id(orden.getVersion());
        if (versionId == null || !versionId.equals(entidades.id(operacionProducto.getVersion()))) {
            throw new ConflictException("La operación del producto debe pertenecer a la versión de la orden.");
        }

        // Serializa el primer avance o reporte con los cambios al producto y su unidad.
        var version = entidades.bloquear(VersionProducto.class, versionId);
        UUID productoId = entidades.id(version.getProducto());
        if (productoId == null) {
            throw new ConflictException("La versión de la orden debe estar vinculada a un producto.");
        }
        String unidad = entidades.bloquear(Producto.class, productoId).getUnidad();
        if (unidad == null || unidad.isBlank()) {
            throw new ConflictException("El producto debe tener una unidad para registrar el avance.");
        }
    }

    boolean hayAvancesDeVersion(UUID versionId) {
        return registros.existsByOperacionOrden_Orden_Version_Id(versionId) || reportes.existsByVersionId(versionId)
                || Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM porciones_lote p JOIN ordenes_produccion o ON o.id = p.orden_id
                               WHERE o.version_id = ?)
                """, Boolean.class, versionId));
    }

    boolean hayAvancesDeProducto(UUID productoId) {
        return registros.existsByOperacionOrden_Orden_Version_Producto_Id(productoId)
                || reportes.existsByProductoId(productoId)
                || Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM porciones_lote p JOIN ordenes_produccion o ON o.id = p.orden_id
                               JOIN versiones_producto v ON v.id = o.version_id WHERE v.producto_id = ?)
                """, Boolean.class, productoId));
    }
}
