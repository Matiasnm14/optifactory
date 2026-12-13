package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.RecursoCompatible;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Set;
import java.util.List;
import java.util.UUID;

public interface RecursoCompatibleRepository extends JpaRepository<RecursoCompatible, UUID>,
        JpaSpecificationExecutor<RecursoCompatible> {

    @Query("""
            select distinct o.id as operacionId, o.nombre as operacionNombre,
                m.id as maquinaId, m.codigo as maquinaCodigo, m.nombre as maquinaNombre
            from RecursoCompatible r join r.operacion o join r.maquina m left join r.linea l
            where o.version.id = :versionId and m.linea.id = :lineaId and m.activo = true
              and (l.id is null or l.id = :lineaId)
            order by o.nombre, o.id, m.nombre, m.id
            """)
    List<MaquinaCompatible> maquinasCompatibles(UUID versionId, UUID lineaId);

    interface MaquinaCompatible {
        UUID getOperacionId();
        String getOperacionNombre();
        UUID getMaquinaId();
        String getMaquinaCodigo();
        String getMaquinaNombre();
    }

    static Specification<RecursoCompatible> deOperacion(UUID operacionId) {
        return (raiz, consulta, criterios) -> criterios.equal(raiz.get("operacion").get("id"), operacionId);
    }

    static Specification<RecursoCompatible> visibles(Set<UUID> areas) {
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
