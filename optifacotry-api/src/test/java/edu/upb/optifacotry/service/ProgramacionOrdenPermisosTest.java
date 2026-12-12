package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ProgramarOrdenRequestDto;
import edu.upb.optifacotry.repository.entity.Area;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.VersionProducto;
import edu.upb.optifacotry.repository.repos.EventoOrdenRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProgramacionOrdenPermisosTest {

    @Test
    void exigeRolYAreaVigentesAntesDeGuardar() {
        var ordenes = mock(OrdenProduccionRepository.class);
        var eventos = mock(EventoOrdenRepository.class);
        var permisos = mock(PermisosService.class);
        var entidades = mock(EntidadesJpa.class);
        var mantenimiento = mock(VerificacionMantenimientoProgramado.class);
        var servicio = new ProgramacionOrdenService(ordenes, eventos, mock(OrdenProduccionService.class),
                mock(SeleccionProgramacion.class), mantenimiento, permisos, entidades,
                JsonMapper.builder().build(), new HorarioPlanta("America/La_Paz"));
        var orden = new OrdenProduccion();
        var area = new Area();
        var version = new VersionProducto();
        var linea = mock(Linea.class);
        orden.setArea(area);
        orden.setVersion(version);
        orden.setEstado("BORRADOR");
        UUID ordenId = UUID.randomUUID();
        UUID areaId = UUID.randomUUID();
        UUID lineaId = UUID.randomUUID();
        UUID usuarioId = UUID.randomUUID();
        var areas = Set.of(areaId);
        var rol = Set.of("SUPERVISION_PRODUCCION");
        when(ordenes.bloquearVisible(ordenId, areas)).thenReturn(Optional.of(orden));
        when(entidades.id(area)).thenReturn(areaId);
        when(entidades.id(version)).thenReturn(UUID.randomUUID());
        when(entidades.bloquear(Linea.class, lineaId)).thenReturn(linea);
        when(linea.getId()).thenReturn(lineaId);
        when(permisos.actorActual()).thenReturn(new PermisosService.Actor(usuarioId, areas, rol));
        var propuesta = new ProgramarOrdenRequestDto(lineaId, UUID.randomUUID(),
                Instant.parse("2026-12-19T10:00:00Z"), Instant.parse("2026-12-19T14:00:00Z"), null, null);

        when(permisos.actorActualParaEscritura()).thenReturn(new PermisosService.Actor(usuarioId, areas, Set.of()));
        assertThatThrownBy(() -> servicio.guardar(ordenId, propuesta)).isInstanceOf(ForbiddenOperationException.class);

        when(permisos.actorActualParaEscritura()).thenReturn(new PermisosService.Actor(usuarioId, Set.of(), rol));
        assertThatThrownBy(() -> servicio.guardar(ordenId, propuesta)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(eventos, mantenimiento);
    }
}
