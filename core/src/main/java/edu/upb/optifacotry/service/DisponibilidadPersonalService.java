package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.AsignacionPersonalResponseDto;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadPersonalResponseDto;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadPersonalResponseDto.Periodo;
import edu.upb.optifacotry.repository.dto.response.TurnoResponseDto;
import edu.upb.optifacotry.repository.entity.AsignacionPersonal;
import edu.upb.optifacotry.repository.entity.PeriodoPersonal;
import edu.upb.optifacotry.repository.entity.PersonaCapacitacion;
import edu.upb.optifacotry.repository.repos.AsignacionPersonalRepository;
import edu.upb.optifacotry.repository.repos.PeriodoPersonalRepository;
import edu.upb.optifacotry.repository.repos.PersonaCapacitacionRepository;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class DisponibilidadPersonalService {

    private static final Sort ORDEN_INTERVALOS = Sort.by("inicio", "id");

    private final PersonaService personas;
    private final PeriodoPersonalRepository periodos;
    private final AsignacionPersonalRepository asignaciones;
    private final PersonaCapacitacionRepository capacitaciones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final VigenciaCapacitacion vigencia;

    public DisponibilidadPersonalService(PersonaService personas, PeriodoPersonalRepository periodos,
                                          AsignacionPersonalRepository asignaciones,
                                          PersonaCapacitacionRepository capacitaciones, PermisosService permisos,
                                          EntidadesJpa entidades, VigenciaCapacitacion vigencia) {
        this.personas = personas;
        this.periodos = periodos;
        this.asignaciones = asignaciones;
        this.capacitaciones = capacitaciones;
        this.permisos = permisos;
        this.entidades = entidades;
        this.vigencia = vigencia;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DisponibilidadPersonalResponseDto consultar(UUID personaId, Instant desde, Instant hasta) {
        if (desde == null || hasta == null) {
            throw new InvalidRequestException("La consulta requiere los límites desde y hasta.");
        }
        var intervalo = new IntervaloConsulta(desde, hasta);
        var fechas = vigencia.fechas(intervalo);
        var persona = personas.findById(personaId);
        var areas = permisos.actorActual().areas();
        Instant desdeConsulta = intervalo.desdeExclusivo();
        Instant hastaConsulta = intervalo.hastaExclusivo();

        var filtroPeriodos = PeriodoPersonalRepository.visibles(areas)
                .and(PeriodoPersonalRepository.solapados(personaId, desdeConsulta, hastaConsulta));
        var periodosVisibles = periodos.findAll(filtroPeriodos, ORDEN_INTERVALOS).stream()
                .map(this::resumirPeriodo)
                .toList();

        var filtroAsignaciones = AsignacionPersonalRepository.visibles(areas)
                .and(AsignacionPersonalRepository.solapadas(personaId, desdeConsulta, hastaConsulta));
        var asignacionesVisibles = asignaciones.findAll(filtroAsignaciones, ORDEN_INTERVALOS).stream()
                .map(this::resumirAsignacion)
                .toList();

        var filtroCapacitaciones = PersonaCapacitacionRepository.visibles(areas)
                .and((raiz, consulta, criterios) -> criterios.equal(raiz.get("persona").get("id"), personaId));
        var capacitacionesVisibles = capacitaciones.findAll(filtroCapacitaciones, Sort.by("obtenidaEn", "id")).stream()
                .map(registro -> resumirCapacitacion(registro, fechas))
                .toList();

        return new DisponibilidadPersonalResponseDto(persona, desde, hasta, vigencia.zonaHoraria(), periodosVisibles,
                asignacionesVisibles, capacitacionesVisibles);
    }

    private Periodo resumirPeriodo(PeriodoPersonal entidad) {
        var turno = entidad.getTurno();
        var datosTurno = turno == null ? null
                : new TurnoResponseDto(turno.getId(), turno.getNombre(), turno.getInicio(), turno.getFin());
        return new Periodo(entidad.getId(), entidad.getTipo(), entidad.getInicio(), entidad.getFin(),
                entidad.getMotivo(), datosTurno);
    }

    private AsignacionPersonalResponseDto resumirAsignacion(AsignacionPersonal entidad) {
        return new AsignacionPersonalResponseDto(entidad.getId(), entidades.id(entidad.getPersona()),
                entidades.id(entidad.getLinea()), entidades.id(entidad.getOperacionOrden()), entidad.getInicio(),
                entidad.getFin(), entidades.id(entidad.getResponsable()));
    }

    private DisponibilidadPersonalResponseDto.Capacitacion resumirCapacitacion(
            PersonaCapacitacion registro, VigenciaCapacitacion.Fechas fechas) {
        var capacitacion = registro.getCapacitacion();
        String codigo = capacitacion == null ? null : capacitacion.getCodigo();
        String nombre = capacitacion == null ? null : capacitacion.getNombre();
        var estado = vigencia.estado(registro, fechas);
        return new DisponibilidadPersonalResponseDto.Capacitacion(registro.getId(), entidades.id(capacitacion),
                codigo, nombre, registro.getObtenidaEn(), registro.getVenceEn(), estado);
    }

}
