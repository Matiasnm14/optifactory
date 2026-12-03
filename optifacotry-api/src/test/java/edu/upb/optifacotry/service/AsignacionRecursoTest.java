package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.RecursoCompatibleResponseDto;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.repos.RecursoCompatibleRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AsignacionRecursoTest {
    private final EntidadesJpa entidades = mock(EntidadesJpa.class);
    private final RecursoCompatibleService service = new RecursoCompatibleService(
            mock(RecursoCompatibleRepository.class), mock(PermisosService.class), entidades,
            mock(AuditoriaCambioService.class));

    @Test
    void impideNuevaAsignacionDeMaquinaDesactivada() {
        UUID maquinaId = UUID.randomUUID();
        Maquina maquina = new Maquina();
        maquina.setActivo(false);
        when(entidades.bloquear(Maquina.class, maquinaId)).thenReturn(maquina);
        RecursoCompatibleResponseDto asignacion = new RecursoCompatibleResponseDto(
                UUID.randomUUID(), null, null, maquinaId, null, null, null);

        assertThatThrownBy(() -> service.validarAsignacion(asignacion)).isInstanceOf(ConflictException.class);
    }

    @Test
    void impideNuevaAsignacionDeLineaDesactivada() {
        UUID lineaId = UUID.randomUUID();
        Linea linea = new Linea();
        linea.setActivo(false);
        when(entidades.bloquear(Linea.class, lineaId)).thenReturn(linea);
        RecursoCompatibleResponseDto asignacion = new RecursoCompatibleResponseDto(
                UUID.randomUUID(), null, lineaId, null, null, null, null);

        assertThatThrownBy(() -> service.validarAsignacion(asignacion)).isInstanceOf(ConflictException.class);
    }

    @Test
    void permiteAsignarMaquinaActiva() {
        UUID maquinaId = UUID.randomUUID();
        Maquina maquina = new Maquina();
        maquina.setActivo(true);
        when(entidades.bloquear(Maquina.class, maquinaId)).thenReturn(maquina);
        RecursoCompatibleResponseDto asignacion = new RecursoCompatibleResponseDto(
                UUID.randomUUID(), null, null, maquinaId, null, null, null);

        assertThatCode(() -> service.validarAsignacion(asignacion)).doesNotThrowAnyException();
    }
}
