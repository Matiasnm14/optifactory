package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Inspeccion;
import edu.upb.optifacotry.repository.entity.ResultadoInspeccion;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface ResultadoInspeccionRepository extends JpaRepository<ResultadoInspeccion, UUID>,
        JpaSpecificationExecutor<ResultadoInspeccion> {

    List<ResultadoInspeccion> findByInspeccion_IdOrderByControl_IdAscIdAsc(UUID inspeccionId);

    List<ResultadoInspeccion> findByMuestra_IdOrderByControl_IdAscIdAsc(UUID muestraId);

    boolean existsByMuestra_IdAndControl_Id(UUID muestraId, UUID controlId);

    @Query("select r.inspeccion.id from ResultadoInspeccion r where r.id = :id")
    Optional<UUID> findInspeccionId(UUID id);

    static Specification<ResultadoInspeccion> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            Join<ResultadoInspeccion, Inspeccion> inspeccion = raiz.join("inspeccion", JoinType.LEFT);
            return InspeccionRepository.ambito(inspeccion, criterios, areas);
        };
    }
}
