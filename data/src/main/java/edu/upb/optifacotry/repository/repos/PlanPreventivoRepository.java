package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.PlanPreventivo;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface PlanPreventivoRepository extends JpaRepository<PlanPreventivo, UUID>,
        JpaSpecificationExecutor<PlanPreventivo> {

    @Query(value = """
            SELECT CASE WHEN pg_input_is_valid(CAST(:valor AS text), 'interval') THEN
                CAST(:valor AS interval) > interval '0'
                AND extract(year FROM CAST(:valor AS interval)) >= 0
                AND extract(month FROM CAST(:valor AS interval)) >= 0
                AND extract(day FROM CAST(:valor AS interval)) >= 0
                AND extract(hour FROM CAST(:valor AS interval)) >= 0
                AND extract(minute FROM CAST(:valor AS interval)) >= 0
                AND extract(second FROM CAST(:valor AS interval)) >= 0
            ELSE false END
            """, nativeQuery = true)
    boolean frecuenciaTiempoValida(@Param("valor") String valor);

    @Query(value = """
            SELECT to_char(gs AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
            FROM planes_preventivos p
            CROSS JOIN LATERAL generate_series(
                p.fecha_base + p.frecuencia_tiempo,
                CAST(:ahora AS timestamptz),
                p.frecuencia_tiempo
            ) AS gs
            WHERE p.id = :planId
            ORDER BY gs DESC
            LIMIT 1
            """, nativeQuery = true)
    List<String> vencimientosPorFecha(@Param("planId") UUID planId, @Param("ahora") Instant ahora);

    static Specification<PlanPreventivo> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var maquina = raiz.join("maquina", JoinType.LEFT);
            var lineaMaquina = maquina.join("linea", JoinType.LEFT);
            var areaLineaMaquina = lineaMaquina.join("area", JoinType.LEFT);
            return areaLineaMaquina.get("id").in(areas);
        };
    }
}
