package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.RevisionPreventiva;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface RevisionPreventivaRepository extends JpaRepository<RevisionPreventiva, UUID>,
        JpaSpecificationExecutor<RevisionPreventiva> {

    Optional<RevisionPreventiva> findByPlan_IdAndMaquina_IdAndClaveVencimiento(
            UUID planId, UUID maquinaId, String claveVencimiento);

    boolean existsByPlan_IdAndMaquina_IdAndEstadoIn(
            UUID planId, UUID maquinaId, Collection<String> estados);

    boolean existsByPlan_Id(UUID planId);

    @Query("""
            select r from RevisionPreventiva r join fetch r.maquina m
            where m.linea.id = :lineaId and m.activo = true and r.ventanaConfirmada = true
              and (r.estado is null or r.estado <> 'COMPLETADA')
              and (r.inicioIndisponibilidad >= r.finIndisponibilidad
                or ((r.inicioIndisponibilidad is null or r.inicioIndisponibilidad < :hasta)
                and (r.finIndisponibilidad is null or r.finIndisponibilidad > :desde)))
            order by r.inicioIndisponibilidad, r.id
            """)
    List<RevisionPreventiva> ventanasParaProgramar(UUID lineaId, Instant desde, Instant hasta);

    @Query("""
            select (count(r) > 0) from RevisionPreventiva r
            where r.maquina.id = :maquinaId and r.ventanaConfirmada = true
              and (r.estado is null or r.estado <> 'COMPLETADA')
              and exists (
                  select 1 from OrdenProduccion o
                  where o.linea.id = :lineaId and o.area.id = :areaId and o.estado in :estadosOrden
                    and (o.inicioProgramado >= o.finProgramado
                      or r.inicioIndisponibilidad >= r.finIndisponibilidad
                      or ((o.finProgramado is null or r.inicioIndisponibilidad is null
                            or o.finProgramado > r.inicioIndisponibilidad)
                        and (o.inicioProgramado is null or r.finIndisponibilidad is null
                            or o.inicioProgramado < r.finIndisponibilidad)))
              )
            """)
    boolean interfiereConOrdenVigente(UUID maquinaId, UUID lineaId, UUID areaId, Collection<String> estadosOrden);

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
