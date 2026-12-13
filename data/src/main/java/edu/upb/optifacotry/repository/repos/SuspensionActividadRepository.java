package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.SuspensionActividad;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Set;
import java.util.UUID;

public interface SuspensionActividadRepository extends JpaRepository<SuspensionActividad, UUID>,
        JpaSpecificationExecutor<SuspensionActividad> {

    boolean existsByReporte_IdAndReanudadoEnIsNull(UUID reporteId);

    @Query("""
            select (count(s) > 0) from SuspensionActividad s
            left join s.operacionOrden operacion left join operacion.orden orden
            where (s.reanudadoEn is null or s.reanudadoPor is null) and (
                (s.linea is null and s.operacionOrden is null and s.area.id = :areaId)
                or s.linea.id = :lineaId or orden.linea.id = :lineaId)
            """)
    boolean existeSuspensionParaLinea(@Param("areaId") UUID areaId, @Param("lineaId") UUID lineaId);

    @Query("""
            select (count(s) > 0) from SuspensionActividad s
            left join s.operacionOrden operacion left join operacion.orden orden
            where (s.reanudadoEn is null or s.reanudadoPor is null) and (
                (s.linea is null and s.operacionOrden is null and s.area.id = :areaId)
                or (s.operacionOrden is null and s.linea.id = :lineaId) or orden.id = :ordenId)
            """)
    boolean existeSuspensionParaOrden(UUID ordenId, UUID areaId, UUID lineaId);

    static Specification<SuspensionActividad> delReporte(UUID reporteId) {
        return (raiz, consulta, criterios) -> criterios.equal(raiz.get("reporte").get("id"), reporteId);
    }

    static Specification<SuspensionActividad> activaEn(UUID reporteId, UUID areaId, UUID lineaId, UUID operacionId) {
        return delReporte(reporteId).and((raiz, consulta, criterios) -> {
            var vigente = criterios.isNull(raiz.get("reanudadoEn"));
            var operacion = raiz.get("operacionOrden");
            var linea = raiz.get("linea");
            if (operacionId != null) {
                return criterios.and(vigente, criterios.equal(operacion.get("id"), operacionId));
            }
            if (lineaId != null) {
                return criterios.and(vigente, operacion.isNull(), criterios.equal(linea.get("id"), lineaId));
            }
            return criterios.and(vigente, operacion.isNull(), linea.isNull(),
                    criterios.equal(raiz.get("area").get("id"), areaId));
        });
    }

    static Specification<SuspensionActividad> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var reporte = raiz.join("reporte", JoinType.LEFT);
            var areaReporte = reporte.join("area", JoinType.LEFT);
            var area = raiz.join("area", JoinType.LEFT);
            var linea = raiz.join("linea", JoinType.LEFT);
            var areaLinea = linea.join("area", JoinType.LEFT);
            var operacionOrden = raiz.join("operacionOrden", JoinType.LEFT);
            var ordenOperacionOrden = operacionOrden.join("orden", JoinType.LEFT);
            var lineaOrdenOperacionOrden = ordenOperacionOrden.join("linea", JoinType.LEFT);
            var areaLineaOrdenOperacionOrden = lineaOrdenOperacionOrden.join("area", JoinType.LEFT);
            return AmbitoConsulta.visibles(criterios,
                    AmbitoConsulta.area(areaReporte.get("id"), areas),
                    AmbitoConsulta.area(area.get("id"), areas),
                    AmbitoConsulta.area(areaLinea.get("id"), areas),
                    AmbitoConsulta.area(areaLineaOrdenOperacionOrden.get("id"), areas));
        };
    }
}
