package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.RecursoCompatible;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.RecursoCompatibleRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AsignacionRecursoTest {
    private final RecursoCompatibleService service = new RecursoCompatibleService(
            mock(RecursoCompatibleRepository.class), mock(PermisosService.class), mock(EntidadesJpa.class),
            mock(AuditoriaCambioService.class), mock(LineaRepository.class), mock(OrdenProduccionRepository.class));

    @Test
    void impideNuevaAsignacionDeMaquinaDesactivada() {
        Maquina maquina = new Maquina();
        maquina.setActivo(false);
        RecursoCompatible asignacion = new RecursoCompatible();
        asignacion.setMaquina(maquina);

        assertThatThrownBy(() -> service.validarDestino(asignacion)).isInstanceOf(ConflictException.class);
    }

    @Test
    void impideNuevaAsignacionDeLineaDesactivada() {
        Linea linea = new Linea();
        linea.setActivo(false);
        RecursoCompatible asignacion = new RecursoCompatible();
        asignacion.setLinea(linea);

        assertThatThrownBy(() -> service.validarDestino(asignacion)).isInstanceOf(ConflictException.class);
    }

    @Test
    void permiteAsignarMaquinaActiva() {
        Maquina maquina = new Maquina();
        maquina.setActivo(true);
        RecursoCompatible asignacion = new RecursoCompatible();
        asignacion.setMaquina(maquina);

        assertThatCode(() -> service.validarDestino(asignacion)).doesNotThrowAnyException();
    }
}
