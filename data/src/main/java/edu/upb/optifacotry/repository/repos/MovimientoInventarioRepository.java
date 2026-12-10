package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.MovimientoInventario;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface MovimientoInventarioRepository extends JpaRepository<MovimientoInventario, UUID>,
        JpaSpecificationExecutor<MovimientoInventario> {

    Optional<MovimientoInventario> findByClaveOperacion(UUID claveOperacion);
    boolean existsByArticulo_Id(UUID articuloId);

    static Specification<MovimientoInventario> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var lote = raiz.join("lote", JoinType.LEFT);
            var operacionOrigenLote = lote.join("operacionOrigen", JoinType.LEFT);
            var ordenOperacionOrigenLote = operacionOrigenLote.join("orden", JoinType.LEFT);
            var operacionOrden = raiz.join("operacionOrden", JoinType.LEFT);
            var ordenOperacionOrden = operacionOrden.join("orden", JoinType.LEFT);
            var intervencion = raiz.join("intervencion", JoinType.LEFT);
            var maquinaIntervencion = intervencion.join("maquina", JoinType.LEFT);
            var lineaMaquinaIntervencion = maquinaIntervencion.join("linea", JoinType.LEFT);
            var areaLineaMaquinaIntervencion = lineaMaquinaIntervencion.join("area", JoinType.LEFT);
            var movimientoOrigen = raiz.join("movimientoOrigen", JoinType.LEFT);
            var operacionOrdenMovimientoOrigen = movimientoOrigen.join("operacionOrden", JoinType.LEFT);
            var ordenOperacionOrdenMovimientoOrigen = operacionOrdenMovimientoOrigen.join("orden", JoinType.LEFT);
            var intervencionOrigen = movimientoOrigen.join("intervencion", JoinType.LEFT);
            var maquinaOrigen = intervencionOrigen.join("maquina", JoinType.LEFT);
            var lineaOrigen = maquinaOrigen.join("linea", JoinType.LEFT);
            var generales = criterios.and(operacionOrigenLote.get("id").isNull(), operacionOrden.get("id").isNull(),
                    intervencion.get("id").isNull(), operacionOrdenMovimientoOrigen.get("id").isNull(),
                    intervencionOrigen.get("id").isNull());
            return criterios.or(generales, AmbitoConsulta.visibles(criterios,
                    AmbitoConsulta.area(ordenOperacionOrigenLote.join("area", JoinType.LEFT).get("id"), areas),
                    AmbitoConsulta.area(ordenOperacionOrden.join("area", JoinType.LEFT).get("id"), areas),
                    AmbitoConsulta.area(areaLineaMaquinaIntervencion.get("id"), areas),
                    AmbitoConsulta.area(ordenOperacionOrdenMovimientoOrigen.join("area", JoinType.LEFT).get("id"), areas),
                    AmbitoConsulta.area(lineaOrigen.join("area", JoinType.LEFT).get("id"), areas)));
        };
    }
}
