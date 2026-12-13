package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.dto.request.ConsultaOrdenProduccionRequestDto;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public interface OrdenProduccionRepository extends JpaRepository<OrdenProduccion, UUID>,
        JpaSpecificationExecutor<OrdenProduccion> {

    @Override
    @EntityGraph(attributePaths = {"version.producto", "linea"})
    Page<OrdenProduccion> findAll(Specification<OrdenProduccion> especificacion, Pageable pageable);

    @Query(value = "select nextval('ordenes_produccion_codigo_seq')", nativeQuery = true)
    long siguienteNumeroCodigo();

    boolean existsByLinea_Id(UUID lineaId);

    boolean existsByVersion_Id(UUID versionId);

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
            String identificador = filtros.identificador();
            if (identificador != null) {
                UUID id = uuidCanonico(identificador);
                condiciones.add(id == null
                        ? criterios.equal(criterios.upper(orden.get("codigo")), identificador.toUpperCase(Locale.ROOT))
                        : criterios.equal(orden.get("id"), id));
            }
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
                condiciones.add(criterios.equal(criterios.upper(criterios.trim(orden.get("prioridad"))),
                        filtros.prioridad().toUpperCase(Locale.ROOT)));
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

    private static UUID uuidCanonico(String texto) {
        if (texto.length() == 36) {
            try {
                UUID id = UUID.fromString(texto);
                if (id.toString().equalsIgnoreCase(texto)) {
                    return id;
                }
            } catch (IllegalArgumentException exception) {
                return null;
            }
        }
        return null;
    }
}
