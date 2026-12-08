package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.AuditoriaCambio;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AuditoriaCambioRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AuditoriaCambioServiceTest {
    @Test
    void registraResponsableFechaEHistorialDeLaEntidad() {
        AuditoriaCambioRepository repository = mock(AuditoriaCambioRepository.class);
        AuditoriaCambioService service = new AuditoriaCambioService(repository, mock(EntidadesJpa.class),
                mock(PermisosService.class), JsonMapper.builder().build());
        Usuario actor = new Usuario();
        UUID id = UUID.randomUUID();
        var anterior = JsonNodeFactory.instance.objectNode().put("activo", true);
        var nuevo = JsonNodeFactory.instance.objectNode().put("activo", false);
        Instant inicio = Instant.now();

        service.agregarAuditoria("maquinas", id, "ACTUALIZAR", anterior, nuevo, null, actor);

        ArgumentCaptor<AuditoriaCambio> captor = ArgumentCaptor.forClass(AuditoriaCambio.class);
        verify(repository).saveAndFlush(captor.capture());
        AuditoriaCambio cambio = captor.getValue();
        assertThat(cambio.getEntidad()).isEqualTo("maquinas");
        assertThat(cambio.getRegistroId()).isEqualTo(id);
        assertThat(cambio.getAccion()).isEqualTo("ACTUALIZAR");
        assertThat(cambio.getUsuario()).isSameAs(actor);
        assertThat(cambio.getOcurridoEn()).isAfterOrEqualTo(inicio);
        assertThat(cambio.getValoresAnteriores()).isEqualTo(anterior);
        assertThat(cambio.getValoresNuevos()).isEqualTo(nuevo);
    }
}
