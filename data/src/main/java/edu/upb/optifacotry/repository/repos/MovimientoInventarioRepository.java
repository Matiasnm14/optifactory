package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.MovimientoInventario;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface MovimientoInventarioRepository extends JpaRepository<MovimientoInventario, UUID>,
        JpaSpecificationExecutor<MovimientoInventario> {
    java.util.List<MovimientoInventario> findTop2ByDetalleRecepcion_IdOrderByIdAsc(UUID detalleId);

    Optional<MovimientoInventario> findByClaveOperacion(UUID claveOperacion);
    boolean existsByArticulo_Id(UUID articuloId);
    boolean existsByLote_Id(UUID loteId);
    boolean existsByMovimientoOrigen_IdAndTipo(UUID movimientoOrigenId, String tipo);

    static Specification<MovimientoInventario> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            Join<MovimientoInventario, Lote> lote = raiz.join("lote", JoinType.LEFT);
            var operacionOrigenLote = lote.join("operacionOrigen", JoinType.LEFT);
            var operacionOrden = raiz.join("operacionOrden", JoinType.LEFT);
            var ordenOperacionOrden = operacionOrden.join("orden", JoinType.LEFT);
            Join<?, Intervencion> intervencion = raiz.join("intervencion", JoinType.LEFT);
            var movimientoOrigen = raiz.join("movimientoOrigen", JoinType.LEFT);
            var operacionOrdenMovimientoOrigen = movimientoOrigen.join("operacionOrden", JoinType.LEFT);
            var ordenOperacionOrdenMovimientoOrigen = operacionOrdenMovimientoOrigen.join("orden", JoinType.LEFT);
            Join<?, Intervencion> intervencionOrigen = movimientoOrigen.join("intervencion", JoinType.LEFT);
            var generales = criterios.and(operacionOrigenLote.get("id").isNull(), lote.get("area").isNull(), operacionOrden.get("id").isNull(),
                    operacionOrdenMovimientoOrigen.get("id").isNull());
            var ambitoProduccion = criterios.or(generales, AmbitoConsulta.visibles(criterios,
                    AmbitoConsulta.area(LoteRepository.areaDe(lote, criterios), areas),
                    AmbitoConsulta.area(ordenOperacionOrden.join("area", JoinType.LEFT).get("id"), areas),
                    AmbitoConsulta.area(ordenOperacionOrdenMovimientoOrigen.join("area", JoinType.LEFT).get("id"), areas)));
            var detalleRecepcion = raiz.join("detalleRecepcion", JoinType.LEFT);
            var recepcion = detalleRecepcion.join("recepcion", JoinType.LEFT);
            return criterios.and(ambitoProduccion,
                    criterios.or(detalleRecepcion.get("id").isNull(), recepcion.get("area").get("id").in(areas)),
                    criterios.or(intervencion.get("id").isNull(), IntervencionRepository.visiblesDesde(intervencion, areas, criterios)),
                    criterios.or(intervencionOrigen.get("id").isNull(),
                            IntervencionRepository.visiblesDesde(intervencionOrigen, areas, criterios)));
        };
    }
}
