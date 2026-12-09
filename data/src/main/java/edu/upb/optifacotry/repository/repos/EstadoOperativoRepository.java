package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.EstadoOperativo;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface EstadoOperativoRepository extends JpaRepository<EstadoOperativo, UUID>,
        JpaSpecificationExecutor<EstadoOperativo> {

    @Query(value = """
            SELECT * FROM historial_estados_operativos
            WHERE maquina_id = :maquinaId AND recibido_en IS NOT NULL
            ORDER BY COALESCE(origen_en, recibido_en) DESC, recibido_en DESC, id DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<EstadoOperativo> ultimoEstadoDeMaquina(@Param("maquinaId") UUID maquinaId);

    @Query(value = """
            SELECT DISTINCT ON (e.linea_id)
                e.linea_id AS "lineaId", e.estado AS "estado", e.tipo_fuente AS "tipoFuente",
                f.id AS "fuenteId", f.nombre AS "fuenteNombre",
                coalesce(e.origen_en, e.recibido_en) AS "ultimaActualizacion",
                e.recibido_en AS "recibidoEn",
                coalesce(f.ultima_comunicacion_valida, m.recibido_en) AS "ultimaComunicacionValida",
                extract(epoch FROM f.tiempo_maximo_silencio) AS "silencioSegundos"
            FROM historial_estados_operativos e
            LEFT JOIN mensajes_recibidos m ON m.id = e.mensaje_id AND e.tipo_fuente = 'INTEGRADA'
            LEFT JOIN fuentes_integracion f ON f.id = m.fuente_id
            LEFT JOIN maquinas equipo ON equipo.id = e.maquina_id
            LEFT JOIN maquinas origen ON origen.id = m.maquina_id
            WHERE e.linea_id IN (:lineas)
                AND e.estado IN ('OPERANDO', 'DISPONIBLE', 'DETENIDA')
                AND e.recibido_en <= :ahora
                AND coalesce(e.origen_en, e.recibido_en) <= :ahora
                AND (e.maquina_id IS NULL OR equipo.linea_id = e.linea_id)
                AND (e.tipo_fuente = 'MANUAL' OR
                    (e.tipo_fuente = 'INTEGRADA' AND m.valido = true AND f.id IS NOT NULL
                     AND origen.linea_id = e.linea_id
                     AND (e.maquina_id IS NULL OR e.maquina_id = m.maquina_id)))
            ORDER BY e.linea_id, coalesce(e.origen_en, e.recibido_en) DESC,
                     e.recibido_en DESC, e.id DESC
            """, nativeQuery = true)
    List<EstadoLineaSnapshot> ultimosEstadosDeLineas(Set<UUID> lineas, Instant ahora);

    static Specification<EstadoOperativo> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var linea = raiz.join("linea", JoinType.LEFT);
            var areaLinea = linea.join("area", JoinType.LEFT);
            var maquina = raiz.join("maquina", JoinType.LEFT);
            var lineaMaquina = maquina.join("linea", JoinType.LEFT);
            var areaLineaMaquina = lineaMaquina.join("area", JoinType.LEFT);
            return AmbitoConsulta.visibles(criterios,
                    AmbitoConsulta.area(areaLinea.get("id"), areas),
                    AmbitoConsulta.area(areaLineaMaquina.get("id"), areas));
        };
    }
}
