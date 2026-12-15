package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.CalidadLoteResponseDto;
import edu.upb.optifacotry.repository.dto.response.LoteResponseDto;
import org.junit.jupiter.api.Test;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TrazabilidadLoteServiceTests {
    @Test
    void informaOrigenSinOrdenCuandoElLoteYaFueAutorizado() {
        UUID id = UUID.randomUUID(), area = UUID.randomUUID();
        var lotes = mock(LoteService.class);
        var permisos = mock(PermisosService.class);
        var consumos = mock(ConsumosLote.class);
        var calidad = mock(CalidadTrazabilidad.class);
        var actor = new PermisosService.Actor(UUID.randomUUID(), Set.of(area), Set.of("CALIDAD"));
        when(permisos.actorActual()).thenReturn(actor);
        when(lotes.findById(id)).thenReturn(new LoteResponseDto(id, UUID.randomUUID(), "PT", null, null,
                UUID.randomUUID(), area));
        when(consumos.usos(id, actor.areas())).thenReturn(new ConsumosLote.Resultado(List.of(), 0, 0, Set.of()));
        when(calidad.consultar(id, null, actor)).thenReturn(new CalidadLoteResponseDto(List.of(), List.of()));
        var sinFilas = mock(JdbcTemplate.class, invocation -> {
            if ("queryForObject".equals(invocation.getMethod().getName())) throw new EmptyResultDataAccessException(1);
            return RETURNS_DEFAULTS.answer(invocation);
        });
        var resultado = new TrazabilidadLoteService(lotes, permisos, consumos, calidad, sinFilas).consultar(id);
        assertThat(resultado.origen()).isNull();
        assertThat(resultado.faltantes()).contains("La operación de origen no tiene una orden visible.")
                .doesNotContain("Sin operación de origen ni consumos de producción registrados.");
    }
}
