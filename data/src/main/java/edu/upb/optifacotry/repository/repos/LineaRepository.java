package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Linea;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface LineaRepository extends JpaRepository<Linea, UUID>, JpaSpecificationExecutor<Linea> {

    String COBERTURA_VERSION = """
            l.area.id = :areaId and l.activo = true
              and exists (select op.id from OperacionProducto op where op.version.id = :versionId)
              and not exists (
                  select op.id from OperacionProducto op
                  where op.version.id = :versionId and not exists (
                      select recurso.id from RecursoCompatible recurso
                      left join recurso.linea lineaDeclarada
                      left join recurso.maquina maquina
                      left join maquina.linea lineaMaquina
                      where recurso.operacion.id = op.id
                        and ((maquina.id is null and lineaDeclarada.id = l.id)
                             or (maquina.activo = true and lineaMaquina.id = l.id
                                 and (lineaDeclarada.id is null or lineaDeclarada.id = l.id)))
                  )
              )
            """;

    @Query("select l from Linea l where " + COBERTURA_VERSION)
    Page<Linea> findCompatiblesConVersion(UUID areaId, UUID versionId, Pageable pageable);

    @Query("select l from Linea l where l.id = :lineaId and " + COBERTURA_VERSION)
    Optional<Linea> findCompatibleConVersion(UUID areaId, UUID versionId, UUID lineaId);

    static Specification<Linea> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var area = raiz.join("area", JoinType.LEFT);
            return area.get("id").in(areas);
        };
    }
}
