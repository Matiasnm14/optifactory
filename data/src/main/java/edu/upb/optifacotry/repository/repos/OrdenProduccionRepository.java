package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.dto.request.ConsultaOrdenProduccionRequestDto;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import jakarta.persistence.LockModeType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface OrdenProduccionRepository extends JpaRepository<OrdenProduccion, UUID>,
        JpaSpecificationExecutor<OrdenProduccion> {

    List<String> ESTADOS_OCUPACION = List.of("PROGRAMADA", "EN_PRODUCCION", "PAUSADA");

    @Override
    @EntityGraph(attributePaths = {"version.producto", "linea"})
    Page<OrdenProduccion> findAll(Specification<OrdenProduccion> especificacion, Pageable pageable);

    @Query(value = "select nextval('ordenes_produccion_codigo_seq')", nativeQuery = true)
    long siguienteNumeroCodigo();

    @Query("""
            select o.id as id, o.codigo as codigo from OrdenProduccion o
            where o.area.id in :areas and upper(o.codigo) = upper(:codigo)
            order by case when o.codigo = :codigo then 0 else 1 end, o.id
            """)
    List<CoincidenciaCodigo> buscarCodigoVisible(String codigo, Set<UUID> areas, Pageable limite);

    interface CoincidenciaCodigo {
        UUID getId();

        String getCodigo();
    }

    boolean existsByLinea_Id(UUID lineaId);
    boolean existsByLinea_IdAndEstadoAndIdNot(UUID lineaId, String estado, UUID ordenExcluida);

    boolean existsByLinea_IdAndVersion_IdAndEstadoIn(UUID lineaId, UUID versionId, List<String> estados);

    @Query("""
            select distinct o.version.id from OrdenProduccion o
            where o.linea.id = :lineaId and o.version is not null and o.estado in :estados
            """)
    List<UUID> versionesVigentesEnLinea(UUID lineaId, List<String> estados);

    @Query("""
            select distinct o.linea.id from OrdenProduccion o
            where o.version.id in :versiones and o.linea is not null and o.estado in :estados
            """)
    List<UUID> lineasVigentesDeVersiones(Set<UUID> versiones, List<String> estados);

    boolean existsByVersion_Id(UUID versionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select orden from OrdenProduccion orden where orden.id = :id and orden.area.id in :areas")
    Optional<OrdenProduccion> bloquearVisible(UUID id, Set<UUID> areas);

    static Specification<OrdenProduccion> ocupanLinea(UUID ordenExcluida, UUID areaId, UUID lineaId) {
        return ocupanLinea(areaId, lineaId).and((raiz, consulta, criterios) ->
                criterios.notEqual(raiz.get("id"), ordenExcluida));
    }

    static Specification<OrdenProduccion> ocupanLinea(UUID areaId, UUID lineaId) {
        return (raiz, consulta, criterios) -> criterios.and(
                criterios.equal(raiz.get("area").get("id"), areaId),
                criterios.equal(raiz.get("linea").get("id"), lineaId),
                raiz.get("estado").in(ESTADOS_OCUPACION));
    }

    @Query("""
            select o.inicioProgramado from OrdenProduccion o
            where o.turno.id = :turnoId and o.estado in :estados
            """)
    List<Instant> iniciosPorTurnoYEstado(UUID turnoId, List<String> estados);

    static Specification<OrdenProduccion> solapanProgramacion(Instant inicio, Instant fin) {
        return (raiz, consulta, criterios) -> {
            var desde = raiz.<Instant>get("inicioProgramado");
            var hasta = raiz.<Instant>get("finProgramado");
            return criterios.and(criterios.lessThan(desde, hasta),
                    criterios.lessThan(desde, fin), criterios.greaterThan(hasta, inicio));
        };
    }

    static Specification<OrdenProduccion> tienenProgramacionIncierta(Instant inicio, Instant fin) {
        return (raiz, consulta, criterios) -> {
            var desde = raiz.<Instant>get("inicioProgramado");
            var hasta = raiz.<Instant>get("finProgramado");
            return criterios.or(criterios.and(criterios.isNull(desde),
                            criterios.or(criterios.isNull(hasta), criterios.greaterThan(hasta, inicio))),
                    criterios.and(criterios.isNull(hasta), criterios.lessThan(desde, fin)),
                    criterios.greaterThanOrEqualTo(desde, hasta));
        };
    }

    static Specification<OrdenProduccion> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            return raiz.get("area").get("id").in(areas);
        };
    }

    static Specification<OrdenProduccion> coincidenCon(ConsultaOrdenProduccionRequestDto filtros) {
        return (orden, consulta, criterios) -> {
            var condiciones = new ArrayList<Predicate>();
            if (filtros.estado() != null) {
                condiciones.add(criterios.equal(orden.get("estado"), filtros.estado().toUpperCase(Locale.ROOT)));
            }
            if (filtros.productoId() != null) {
                condiciones.add(criterios.equal(orden.get("version").get("producto").get("id"), filtros.productoId()));
            }
            if (filtros.lineaId() != null) {
                var linea = orden.join("linea");
                condiciones.add(criterios.equal(linea.get("id"), filtros.lineaId()));
                condiciones.add(criterios.equal(linea.get("area").get("id"), orden.get("area").get("id")));
            }
            if (filtros.prioridad() != null) {
                var prioridad = criterios.function("regexp_replace", String.class, orden.get("prioridad"),
                        criterios.literal("[[:space:]_]+"), criterios.literal(" "), criterios.literal("g"));
                condiciones.add(criterios.equal(criterios.upper(criterios.trim(prioridad)),
                        filtros.prioridad().replaceAll("[_\\s]+", " ").strip().toUpperCase(Locale.ROOT)));
            }
            if (filtros.fechaObjetivoDesde() != null) {
                condiciones.add(criterios.greaterThanOrEqualTo(orden.get("fechaObjetivo"), filtros.fechaObjetivoDesde()));
            }
            if (filtros.fechaObjetivoHasta() != null) {
                condiciones.add(criterios.lessThanOrEqualTo(orden.get("fechaObjetivo"), filtros.fechaObjetivoHasta()));
            }
            return criterios.and(condiciones.toArray(Predicate[]::new));
        };
    }

}
