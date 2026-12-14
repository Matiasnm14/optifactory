package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Parada;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface ParadaRepository extends JpaRepository<Parada, UUID>, JpaSpecificationExecutor<Parada> {

    boolean existsByLinea_Id(UUID lineaId);

    boolean existsByLineaIsNullAndMaquina_Linea_Id(UUID lineaId);

    default List<Parada> paraIndicadores(UUID lineaId, UUID areaId, Instant desde, Instant corte) {
        return findAll((raiz, consulta, criterios) -> {
            raiz.fetch("causa", JoinType.LEFT);
            var linea = raiz.join("linea", JoinType.LEFT);
            var maquina = raiz.join("maquina", JoinType.LEFT);
            var orden = raiz.join("orden", JoinType.LEFT);
            var inicio = raiz.<Instant>get("inicio");
            var fin = raiz.<Instant>get("fin");
            var lineaRegistrada = criterios.and(
                    criterios.equal(linea.get("id"), lineaId),
                    criterios.equal(linea.get("area").get("id"), areaId),
                    criterios.or(orden.get("id").isNull(), criterios.equal(orden.get("area").get("id"), areaId)));
            var lineaPorVerificar = criterios.and(
                    linea.get("id").isNull(),
                    visibles(Set.of(areaId)).toPredicate(raiz, consulta, criterios),
                    criterios.or(criterios.equal(maquina.get("linea").get("id"), lineaId),
                            criterios.equal(orden.get("linea").get("id"), lineaId)));
            return criterios.and(
                    criterios.or(lineaRegistrada, lineaPorVerificar),
                    criterios.or(criterios.and(
                                    criterios.or(inicio.isNull(), criterios.lessThanOrEqualTo(inicio, corte)),
                                    criterios.or(fin.isNull(), criterios.greaterThanOrEqualTo(fin, desde))),
                            criterios.and(criterios.lessThan(fin, inicio),
                                    criterios.lessThanOrEqualTo(fin, corte), criterios.greaterThanOrEqualTo(inicio, desde))));
        });
    }

    static Specification<Parada> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var linea = raiz.join("linea", JoinType.LEFT);
            var areaLinea = linea.join("area", JoinType.LEFT);
            var maquina = raiz.join("maquina", JoinType.LEFT);
            var lineaMaquina = maquina.join("linea", JoinType.LEFT);
            var areaLineaMaquina = lineaMaquina.join("area", JoinType.LEFT);
            var orden = raiz.join("orden", JoinType.LEFT);
            var areaOrden = orden.join("area", JoinType.LEFT);
            var lineaOrden = orden.join("linea", JoinType.LEFT);
            var areaLineaOrden = lineaOrden.join("area", JoinType.LEFT);
            return AmbitoConsulta.visibles(criterios,
                    AmbitoConsulta.area(areaLinea.get("id"), areas),
                    AmbitoConsulta.area(areaLineaMaquina.get("id"), areas),
                    AmbitoConsulta.area(areaOrden.get("id"), areas),
                    AmbitoConsulta.area(areaLineaOrden.get("id"), areas));
        };
    }
}
