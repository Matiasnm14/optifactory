package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.RecursoCompatibleResponseDto;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.repos.RecursoCompatibleRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AsignacionRecursoTest {
    private final RecursoCompatibleService service = new RecursoCompatibleService(mock(RecursoCompatibleRepository.class));
    private final EntityManager entityManager = mock(EntityManager.class);

    @Test
    void impideNuevaAsignacionDeMaquinaDesactivada() {
        service.entityManager = entityManager;
        UUID maquinaId = UUID.randomUUID();
        Maquina maquina = new Maquina();
        maquina.setActivo(false);
        when(entityManager.find(Maquina.class, maquinaId, LockModeType.PESSIMISTIC_WRITE)).thenReturn(maquina);
        RecursoCompatibleResponseDto asignacion = new RecursoCompatibleResponseDto(
                UUID.randomUUID(), null, null, maquinaId, null, null, null);

        assertThatThrownBy(() -> service.despuesDeCrear(null, asignacion, null))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void impideNuevaAsignacionDeLineaDesactivada() {
        service.entityManager = entityManager;
        UUID lineaId = UUID.randomUUID();
        Linea linea = new Linea();
        linea.setActivo(false);
        when(entityManager.find(Linea.class, lineaId, LockModeType.PESSIMISTIC_WRITE)).thenReturn(linea);
        RecursoCompatibleResponseDto asignacion = new RecursoCompatibleResponseDto(
                UUID.randomUUID(), null, lineaId, null, null, null, null);

        assertThatThrownBy(() -> service.despuesDeCrear(null, asignacion, null))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void permiteActualizarUnaAsignacionExistenteSinCambiarSusReferencias() {
        service.entityManager = entityManager;
        RecursoCompatibleResponseDto asignacion = new RecursoCompatibleResponseDto(
                UUID.randomUUID(), UUID.randomUUID(), null, UUID.randomUUID(), null, null, null);

        assertThatCode(() -> service.despuesDeActualizar(null, asignacion, asignacion, null))
                .doesNotThrowAnyException();
        verifyNoInteractions(entityManager);
    }
}
