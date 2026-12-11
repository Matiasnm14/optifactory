package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.RevisionPreventiva;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface RevisionPreventivaRepository extends JpaRepository<RevisionPreventiva, UUID>,
        JpaSpecificationExecutor<RevisionPreventiva> {

    Optional<RevisionPreventiva> findByPlan_IdAndClaveVencimiento(UUID planId, String claveVencimiento);

    List<RevisionPreventiva> findAllByPlan_IdIn(Collection<UUID> planIds);

    boolean existsByPlan_IdAndEstadoIn(UUID planId, Collection<String> estados);

    boolean existsByPlan_Id(UUID planId);

    static Specification<RevisionPreventiva> ventanasConfirmadas(Instant desde, Instant hasta) {
        return (raiz, consulta, criterios) -> criterios.and(
                criterios.isTrue(raiz.get("ventanaConfirmada")),
                criterios.isNotNull(raiz.get("inicioIndisponibilidad")),
                criterios.isNotNull(raiz.get("finIndisponibilidad")),
                criterios.notEqual(raiz.get("estado"), "COMPLETADA"),
                criterios.lessThan(raiz.get("inicioIndisponibilidad"), hasta),
                criterios.greaterThan(raiz.get("finIndisponibilidad"), desde));
    }

    static Specification<RevisionPreventiva> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var maquina = raiz.join("maquina", JoinType.LEFT);
            var lineaMaquina = maquina.join("linea", JoinType.LEFT);
            var areaLineaMaquina = lineaMaquina.join("area", JoinType.LEFT);
            var intervencion = raiz.join("intervencion", JoinType.LEFT);
            var maquinaIntervencion = intervencion.join("maquina", JoinType.LEFT);
            var lineaMaquinaIntervencion = maquinaIntervencion.join("linea", JoinType.LEFT);
            var areaLineaMaquinaIntervencion = lineaMaquinaIntervencion.join("area", JoinType.LEFT);
            return AmbitoConsulta.visibles(criterios,
                    AmbitoConsulta.area(areaLineaMaquina.get("id"), areas),
                    AmbitoConsulta.area(areaLineaMaquinaIntervencion.get("id"), areas));
        };
    }
}
