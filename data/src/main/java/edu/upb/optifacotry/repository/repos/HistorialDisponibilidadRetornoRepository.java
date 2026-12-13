package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.HistorialDisponibilidadRetorno;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface HistorialDisponibilidadRetornoRepository extends JpaRepository<HistorialDisponibilidadRetorno, UUID>,
        JpaSpecificationExecutor<HistorialDisponibilidadRetorno> {
    interface Restricciones {
        UUID getMaquinaId();
        Boolean getParada();
        Boolean getSuspension();
        Boolean getIntervencion();
        Boolean getEvaluacionPendiente();
    }

    @Query("""
            select h from HistorialDisponibilidadRetorno h where h.maquina.id in :ids and h.orden =
                (select max(ultimo.orden) from HistorialDisponibilidadRetorno ultimo where ultimo.maquina = h.maquina)
            """)
    List<HistorialDisponibilidadRetorno> ultimos(@Param("ids") List<UUID> ids);

    @Query(value = """
            SELECT m.id AS "maquinaId",
              EXISTS (SELECT 1 FROM paradas p WHERE p.maquina_id = m.id AND
                (p.fin IS NULL OR (p.fin >= referencia.aprobacion))) AS "parada",
              EXISTS (SELECT 1 FROM retornos_servicio r WHERE r.maquina_id = m.id AND r.registrado_en IS NOT NULL
                AND r.orden_evaluacion = (SELECT max(r2.orden_evaluacion) FROM retornos_servicio r2
                    WHERE r2.intervencion_id = r.intervencion_id AND r2.registrado_en IS NOT NULL)
                AND (r.decision IS NULL OR r.decision <> 'APROBADA')) AS "evaluacionPendiente",
              (EXISTS (SELECT 1 FROM intervenciones i WHERE i.maquina_id = m.id
                   AND (i.estado IS NULL OR i.estado <> 'COMPLETADA'
                     OR NOT EXISTS (SELECT 1 FROM trabajos_intervencion t0 WHERE t0.intervencion_id = i.id)
                     OR NOT EXISTS (SELECT 1 FROM retornos_servicio r0 WHERE r0.intervencion_id = i.id AND r0.registrado_en IS NOT NULL)))
                OR (EXISTS (SELECT 1 FROM trabajos_intervencion t
                    JOIN intervenciones i ON i.id = t.intervencion_id
                    WHERE i.maquina_id = m.id AND t.registrado_en >= referencia.aprobacion))) AS "intervencion",
              EXISTS (SELECT 1 FROM suspensiones_actividad s
                LEFT JOIN operaciones_orden op ON op.id = s.operacion_orden_id
                LEFT JOIN ordenes_produccion o ON o.id = op.orden_id
                WHERE ((s.linea_id IS NULL AND s.operacion_orden_id IS NULL AND s.area_id = l.area_id)
                  OR s.linea_id = l.id OR o.linea_id = l.id)
                AND (s.reanudado_en IS NULL OR s.reanudado_por IS NULL
                     OR (s.reanudado_en >= referencia.aprobacion))) AS "suspension"
            FROM maquinas m JOIN lineas l ON l.id = m.linea_id
            LEFT JOIN historial_disponibilidad_retorno h ON h.orden =
                (SELECT max(x.orden) FROM historial_disponibilidad_retorno x WHERE x.maquina_id = m.id)
            CROSS JOIN LATERAL (
                SELECT COALESCE(CAST(:nuevaAprobacion AS timestamptz),
                    CASE WHEN h.evento = 'RETORNO_APROBADO' THEN h.ocurrido_en END) AS aprobacion
            ) referencia
            WHERE m.id IN (:ids) AND l.area_id IN (:areas)
            """, nativeQuery = true)
    List<Restricciones> restricciones(@Param("ids") List<UUID> ids, @Param("areas") Set<UUID> areas,
            @Param("nuevaAprobacion") Instant nuevaAprobacion);

    static Specification<HistorialDisponibilidadRetorno> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> IntervencionRepository.visiblesDesde(
                raiz.join("evaluacion", JoinType.INNER).join("intervencion", JoinType.INNER), areas, criterios);
    }
}
