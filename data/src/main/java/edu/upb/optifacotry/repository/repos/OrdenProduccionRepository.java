package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface OrdenProduccionRepository extends JpaRepository<OrdenProduccion, UUID>,
        JpaSpecificationExecutor<OrdenProduccion> {

    List<String> ESTADOS_OCUPACION = List.of("PROGRAMADA", "EN_PRODUCCION", "PAUSADA");

    @Query(value = "select nextval('ordenes_produccion_codigo_seq')", nativeQuery = true)
    long siguienteNumeroCodigo();

    boolean existsByLinea_Id(UUID lineaId);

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
}
