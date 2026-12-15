package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ProgramarOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.response.OrdenProduccionResponseDto;
import edu.upb.optifacotry.repository.entity.EventoOrden;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Turno;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.EventoOrdenRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto.Estado.CONFLICTOS;
import static edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto.Estado.SIN_CONFLICTOS;

@Service
public class ProgramacionOrdenService {

    private static final String PROGRAMADA = "PROGRAMADA";
    private static final String BORRADOR = "BORRADOR";
    private static final String CONFIRMAR = "PROGRAMACION_CONFIRMADA";
    private static final String REPROGRAMAR = "ORDEN_REPROGRAMADA";
    static final List<String> TIPOS_EVENTO = List.of(CONFIRMAR, REPROGRAMAR);

    private final OrdenProduccionRepository ordenes;
    private final EventoOrdenRepository eventos;
    private final OrdenProduccionService consultas;
    private final SeleccionProgramacion seleccion;
    private final VerificacionMantenimientoProgramado mantenimiento;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final JsonMapper json;
    private final HorarioPlanta horarioPlanta;

    public ProgramacionOrdenService(OrdenProduccionRepository ordenes, EventoOrdenRepository eventos,
                                    OrdenProduccionService consultas, SeleccionProgramacion seleccion,
                                    VerificacionMantenimientoProgramado mantenimiento, PermisosService permisos,
                                    EntidadesJpa entidades, JsonMapper json,
                                    HorarioPlanta horarioPlanta) {
        this.ordenes = ordenes;
        this.eventos = eventos;
        this.consultas = consultas;
        this.seleccion = seleccion;
        this.mantenimiento = mantenimiento;
        this.permisos = permisos;
        this.entidades = entidades;
        this.json = json;
        this.horarioPlanta = horarioPlanta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    public String zonaHoraria() {
        return horarioPlanta.zonaHoraria();
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    public PeriodoProgramacion resolverPeriodo(LocalDateTime inicio, LocalDateTime fin, Instant inicioInstante, Instant finInstante) {
        var periodo = new IntervaloConsulta(resolverExtremo(inicio, inicioInstante), resolverExtremo(fin, finInstante));
        return new PeriodoProgramacion(periodo.desde(), periodo.hasta());
    }

    private Instant resolverExtremo(LocalDateTime horaLocal, Instant instante) {
        if ((horaLocal == null) == (instante == null)) {
            throw new InvalidRequestException("Indicá una hora local o un instante para cada extremo del período.");
        }
        return instante == null ? horarioPlanta.resolver(horaLocal) : instante;
    }

    public record PeriodoProgramacion(Instant inicioProgramado, Instant finProgramado) {
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrdenProduccionResponseDto guardar(UUID ordenId, ProgramarOrdenRequestDto request) {
        return guardar(ordenId, request, null);
    }

    OrdenProduccionResponseDto guardarAlternativa(UUID ordenId, ProgramarOrdenRequestDto request, UUID aplicacionId) {
        return guardar(ordenId, request, Objects.requireNonNull(aplicacionId));
    }

    boolean admiteAlternativa(String estado) {
        return PROGRAMADA.equals(estado) || "PAUSADA".equals(estado);
    }

    void verificarAlternativa(UUID ordenId, UUID areaId, UUID versionId, ProgramarOrdenRequestDto request) {
        seleccion.lineaCompatible(areaId, versionId, request.lineaId());
        var turno = entidades.referencia(Turno.class, request.turnoId());
        verificarTurno(turno, request.inicioProgramado());
        verificarConflictos(ordenId, areaId, request.lineaId(),
                new IntervaloConsulta(request.inicioProgramado(), request.finProgramado()));
    }

    private OrdenProduccionResponseDto guardar(UUID ordenId, ProgramarOrdenRequestDto request, UUID aplicacionId) {
        var alcanceInicial = permisos.actorActual().areas();
        if (alcanceInicial.isEmpty()) {
            throw new ResourceNotFoundException(ordenId);
        }
        var orden = ordenes.bloquearVisible(ordenId, alcanceInicial)
                .orElseThrow(() -> new ResourceNotFoundException(ordenId));
        UUID areaId = entidades.id(orden.getArea());
        String estadoAnterior = orden.getEstado();
        boolean aplicaAlternativa = aplicacionId != null;
        boolean reprograma = PROGRAMADA.equals(estadoAnterior) || aplicaAlternativa;
        if (aplicaAlternativa ? !admiteAlternativa(estadoAnterior) : !reprograma && !BORRADOR.equals(estadoAnterior)) {
            throw new ConflictException(aplicaAlternativa
                    ? "La orden debe estar programada o pausada para aplicar la alternativa."
                    : "Solo se puede programar una orden en borrador o reprogramar una orden programada.");
        }
        var intervalo = new IntervaloConsulta(request.inicioProgramado().truncatedTo(ChronoUnit.MICROS),
                request.finProgramado().truncatedTo(ChronoUnit.MICROS));
        var antes = new DatosProgramacion(entidades.id(orden.getLinea()), entidades.id(orden.getTurno()),
                orden.getInicioProgramado(), orden.getFinProgramado());
        var despues = new DatosProgramacion(request.lineaId(), request.turnoId(), intervalo.desde(), intervalo.hasta());
        boolean sinCambios = !aplicaAlternativa && reprograma && antes.equals(despues)
                && eventos.existsByOrden_IdAndTipoIn(ordenId, TIPOS_EVENTO);
        Instant marcaAnterior = orden.getProgramadoEn();
        if (!sinCambios && !Objects.equals(marcaAnterior, request.programadoEnEsperado())) {
            throw new ConflictException("La programación cambió. Consulte la orden antes de volver a guardar.");
        }
        UUID versionId = entidades.id(orden.getVersion());
        seleccion.lineaCompatible(areaId, versionId, request.lineaId());
        // versionActiva toma el mismo bloqueo que usa el catálogo al editar las operaciones requeridas.
        consultas.versionActiva(versionId);
        // La fila de la línea serializa confirmaciones de distintas órdenes sobre el mismo recurso.
        var linea = entidades.bloquear(Linea.class, request.lineaId());
        seleccion.lineaCompatible(areaId, versionId, linea.getId());
        var turno = entidades.bloquear(Turno.class, request.turnoId());
        var actor = permisos.actorActualParaEscritura();
        if (!actor.roles().contains("SUPERVISION_PRODUCCION")) {
            throw new ForbiddenOperationException("Se requiere Supervisión de Producción para guardar la programación.");
        }
        if (!actor.areas().contains(areaId)) {
            throw new ResourceNotFoundException(ordenId);
        }
        verificarTurno(turno, intervalo.desde());

        verificarConflictos(ordenId, areaId, linea.getId(), intervalo);
        if (sinCambios) {
            return consultas.toResponse(orden);
        }
        String motivo = request.motivo() == null || request.motivo().isBlank() ? null : request.motivo().strip();
        if (reprograma && motivo == null) {
            throw new InvalidRequestException("La reprogramación requiere un motivo.");
        }

        var responsable = entidades.referencia(Usuario.class, actor.usuarioId());
        Instant registradoEn = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (registradoEn.equals(marcaAnterior)) {
            registradoEn = registradoEn.plus(1, ChronoUnit.MICROS);
        }
        orden.setLinea(linea);
        orden.setTurno(turno);
        orden.setInicioProgramado(intervalo.desde());
        orden.setFinProgramado(intervalo.hasta());
        orden.setProgramadoPor(responsable);
        orden.setProgramadoEn(registradoEn);
        String estadoNuevo = aplicaAlternativa ? estadoAnterior : PROGRAMADA;
        orden.setEstado(estadoNuevo);
        var evento = new EventoOrden();
        evento.setOrden(orden);
        evento.setTipo(reprograma ? REPROGRAMAR : CONFIRMAR);
        evento.setEstadoAnterior(estadoAnterior);
        evento.setEstadoNuevo(estadoNuevo);
        evento.setMotivo(motivo);
        var detalle = json.<tools.jackson.databind.node.ObjectNode>valueToTree(new CambioProgramacion(antes, despues));
        if (aplicaAlternativa) detalle.put("aplicacionAlternativaId", aplicacionId.toString());
        evento.setDetalle(detalle);
        evento.setResponsable(responsable);
        evento.setOcurridoEn(registradoEn);
        eventos.saveAndFlush(evento);
        return consultas.toResponse(orden);
    }

    private void verificarTurno(Turno turno, Instant inicioProgramado) {
        LocalTime empieza = turno.getInicio();
        LocalTime termina = turno.getFin();
        if (empieza == null || termina == null || empieza.equals(termina)) {
            throw new ConflictException("El turno no tiene un horario válido.");
        }
        if (!horarioPlanta.contieneInicio(empieza, termina, inicioProgramado)) {
            throw new InvalidRequestException("El inicio programado debe estar dentro del turno seleccionado.");
        }
    }

    private void verificarConflictos(UUID ordenId, UUID areaId, UUID lineaId, IntervaloConsulta intervalo) {
        var ocupanLinea = OrdenProduccionRepository.ocupanLinea(ordenId, areaId, lineaId);
        if (ordenes.exists(ocupanLinea.and(OrdenProduccionRepository.solapanProgramacion(intervalo.desde(), intervalo.hasta())))) {
            throw new ConflictException("La línea ya tiene una orden que se solapa con el período.");
        }
        if (ordenes.exists(ocupanLinea.and(OrdenProduccionRepository.tienenProgramacionIncierta(intervalo.desde(), intervalo.hasta())))) {
            throw new ConflictException("No se pudieron descartar conflictos con órdenes de período incompleto.");
        }
        var estadoMantenimiento = mantenimiento.consultar(lineaId, intervalo).estado();
        if (estadoMantenimiento == CONFLICTOS) {
            throw new ConflictException("El período se solapa con una ventana de mantenimiento.");
        }
        if (estadoMantenimiento != SIN_CONFLICTOS) {
            throw new ConflictException("Las ventanas de mantenimiento no se pudieron verificar.");
        }
    }

    private record DatosProgramacion(UUID lineaId, UUID turnoId, Instant inicioProgramado, Instant finProgramado) {
    }

    private record CambioProgramacion(DatosProgramacion anterior, DatosProgramacion nuevo) {
    }
}
