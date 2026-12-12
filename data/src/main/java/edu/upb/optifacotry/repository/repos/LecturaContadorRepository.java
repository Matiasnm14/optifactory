package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.LecturaContador;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface LecturaContadorRepository extends JpaRepository<LecturaContador, UUID>,
        JpaSpecificationExecutor<LecturaContador> {

    @Query("""
            select lectura from LecturaContador lectura
            where lectura.maquina.id = :maquinaId and lectura.contador = :contador
            order by lectura.leidoEn desc nulls last, lectura.id desc
            """)
    List<LecturaContador> ultimas(@Param("maquinaId") UUID maquinaId,
                                  @Param("contador") String contador,
                                  Pageable pageable);

    static Specification<LecturaContador> visibles(Set<UUID> areas) {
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
