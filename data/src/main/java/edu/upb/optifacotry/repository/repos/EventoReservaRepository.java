package edu.upb.optifacotry.repository.repos;

import edu.upb.optifacotry.repository.entity.EventoReserva;
import edu.upb.optifacotry.repository.entity.Lote;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Set;
import java.util.UUID;

public interface EventoReservaRepository extends JpaRepository<EventoReserva, UUID>,
        JpaSpecificationExecutor<EventoReserva> {

    static Specification<EventoReserva> visibles(Set<UUID> areas) {
        return (raiz, consulta, criterios) -> {
            if (areas.isEmpty()) {
                return criterios.disjunction();
            }
            var reserva = raiz.join("reserva", JoinType.LEFT);
            var ordenReserva = reserva.join("orden", JoinType.LEFT);
            Join<?, Lote> lote = reserva.join("lote", JoinType.LEFT);
            return AmbitoConsulta.visibles(criterios,
                    AmbitoConsulta.area(ordenReserva.join("area", JoinType.LEFT).get("id"), areas),
                    AmbitoConsulta.area(LoteRepository.areaDe(lote, criterios), areas));
        };
    }
}
