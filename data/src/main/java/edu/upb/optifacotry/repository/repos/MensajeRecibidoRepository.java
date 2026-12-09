package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.MensajeRecibido;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface MensajeRecibidoRepository extends JpaRepository<MensajeRecibido, UUID>,
        JpaSpecificationExecutor<MensajeRecibido> {

    List<MensajeRecibido> findTop100ByMaquinaIdOrderByRecibidoEnDescIdDesc(UUID maquinaId);

    @Query(value = """
            SELECT * FROM mensajes_recibidos
            WHERE maquina_id = :maquinaId AND valido = true
              AND (contenido ->> 'variable' = :variable OR EXISTS (
                  SELECT 1 FROM jsonb_array_elements(
                      CASE WHEN jsonb_typeof(contenido -> 'mediciones') = 'array'
                           THEN contenido -> 'mediciones' ELSE '[]'::jsonb END
                  ) AS item WHERE item ->> 'variable' = :variable
              ))
            ORDER BY COALESCE(origen_en, recibido_en) DESC, recibido_en DESC, id DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<MensajeRecibido> ultimoValorValido(@Param("maquinaId") UUID maquinaId,
                                                @Param("variable") String variable);

    static Specification<MensajeRecibido> visibles(Set<UUID> areas) {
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
