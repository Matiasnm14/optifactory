package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.HabilitacionCorreccionCerradaRequestDto;
import edu.upb.optifacotry.repository.repos.AreaRepository;
import edu.upb.optifacotry.repository.repos.HabilitacionCorreccionCerradaRepository;
import edu.upb.optifacotry.repository.repos.UsuarioRepository;
import edu.upb.optifacotry.repository.repos.UsuarioRolRepository;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HabilitacionCorreccionCerradaServiceTest {
    @Test
    void exigeAdministracionVigenteAntesDeOtorgarORetirar() {
        var habilitaciones = mock(HabilitacionCorreccionCerradaRepository.class);
        var permisos = mock(PermisosService.class);
        var entidades = mock(EntidadesJpa.class);
        var auditoria = mock(AuditoriaCambioService.class);
        var usuarios = mock(UsuarioRepository.class);
        var service = new HabilitacionCorreccionCerradaService(habilitaciones, mock(AreaRepository.class), usuarios,
                mock(UsuarioRolRepository.class), permisos, entidades, auditoria);
        var actorSinAdministracion = new PermisosService.Actor(UUID.randomUUID(), Set.of(),
                Set.of("SUPERVISION_PRODUCCION"));
        when(permisos.actorActualParaEscritura()).thenReturn(actorSinAdministracion);

        var solicitud = new HabilitacionCorreccionCerradaRequestDto(UUID.randomUUID(), UUID.randomUUID());
        assertThatThrownBy(() -> service.otorgar(solicitud)).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.retirar(UUID.randomUUID())).isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(habilitaciones, entidades, usuarios, auditoria);
    }
}
