package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.Maquina;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface MaquinaRepository extends JpaRepository<Maquina, UUID>, JpaSpecificationExecutor<Maquina> {

    @Override
    @EntityGraph(attributePaths = {"linea", "linea.area"})
    Page<Maquina> findAll(Specification<Maquina> filtro, Pageable pageable);

    List<Maquina> findByFuenteIdAndActivoTrue(UUID fuenteId);

    static Specification<Maquina> simuladasActivas(Set<UUID> areas) {
        return visibles(areas).and((raiz, consulta, criterios) -> {
            var fuente = raiz.join("fuente");
            return criterios.and(criterios.isTrue(raiz.get("activo")),
                    criterios.equal(criterios.upper(fuente.get("tipo")), "SIMULADA"),
                    criterios.isNotNull(raiz.get("identificadorExterno")),
                    criterios.notEqual(criterios.trim(raiz.get("identificadorExterno")), ""));
        });
    }

    static Specification<Maquina> buscar(String texto) {
        return (raiz, consulta, criterios) -> {
            String patron = "%" + texto.toLowerCase(java.util.Locale.ROOT)
                    .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            return criterios.or(criterios.like(criterios.lower(raiz.get("codigo")), patron, '\\'),
                    criterios.like(criterios.lower(raiz.get("nombre")), patron, '\\'));
        };
    }

    static Specification<Maquina> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var linea = raiz.join("linea", JoinType.LEFT);
            var areaLinea = linea.join("area", JoinType.LEFT);
            return areaLinea.get("id").in(areas);
        };
    }
}
