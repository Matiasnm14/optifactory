package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.RecursoCompatibleRequestDto;
import edu.upb.optifacotry.repository.entity.RecursoCompatible;
import edu.upb.optifacotry.repository.repos.RecursoCompatibleRepository;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class RecursoCompatibleServiceTest {
    private final ServicioProbado service = new ServicioProbado();

    @Test
    void conservaCapacidadYPermiteRegistrosSinCapacidad() {
        RecursoCompatible entity = new RecursoCompatible();
        service.aplicar(new RecursoCompatibleRequestDto(null, null, null,
                new BigDecimal("123.456789"), "unidades", 3600), entity);
        assertThat(entity.getCapacidadCantidad()).isEqualByComparingTo("123.456789");
        assertThat(entity.getCapacidadUnidad()).isEqualTo("unidades");
        assertThat(entity.getCapacidadPeriodoSegundos()).isEqualTo(3600);

        service.aplicar(new RecursoCompatibleRequestDto(null, null, null, null, null, null), entity);
        assertThat(entity.getCapacidadCantidad()).isNull();
        assertThat(entity.getCapacidadUnidad()).isNull();
        assertThat(entity.getCapacidadPeriodoSegundos()).isNull();
    }

    @Test
    void rechazaCapacidadIncompletaOValoresInvalidos() {
        RecursoCompatible entity = new RecursoCompatible();
        assertThatThrownBy(() -> service.aplicar(new RecursoCompatibleRequestDto(null, null, null,
                BigDecimal.ONE, null, 3600), entity)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.aplicar(new RecursoCompatibleRequestDto(null, null, null,
                BigDecimal.ZERO, "unidades", 3600), entity)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.aplicar(new RecursoCompatibleRequestDto(null, null, null,
                BigDecimal.ONE, "  ", 3600), entity)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.aplicar(new RecursoCompatibleRequestDto(null, null, null,
                BigDecimal.ONE, "unidades", 0), entity)).isInstanceOf(InvalidRequestException.class);
    }

    private static class ServicioProbado extends RecursoCompatibleService {
        ServicioProbado() {
            super(mock(RecursoCompatibleRepository.class), mock(PermisosService.class), mock(EntidadesJpa.class));
        }

        void aplicar(RecursoCompatibleRequestDto request, RecursoCompatible entity) {
            applyRequest(request, entity);
        }
    }
}
