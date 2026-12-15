package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.CancelarOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.request.CerrarOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.request.JustificarResultadoOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.response.AvanceOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.OrdenProduccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.RevisionFinalOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.RevisionFinalOrdenResponseDto.BloqueoCierre;
import edu.upb.optifacotry.repository.dto.response.RevisionFinalOrdenResponseDto.ControlCierre;
import edu.upb.optifacotry.repository.dto.response.RevisionFinalOrdenResponseDto.Estado;
import edu.upb.optifacotry.repository.entity.EventoOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.ReservaMaterial;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.EventoOrdenRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.ReservaMaterialRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
public class FinalizacionOrdenService {
    private static final String FINALIZADA = "FINALIZADA";
    static final String FINALIZAR = "FINALIZAR";
    static final String CERRAR = "CERRAR";
    static final String CANCELAR = "CANCELAR";
    static final String JUSTIFICAR = "JUSTIFICAR_RESULTADO_FINAL";
    private static final Set<String> CANCELABLES = Set.of("BORRADOR", "PROGRAMADA", "EN_PRODUCCION", "PAUSADA");

    private final OrdenProduccionRepository ordenes;
    private final EventoOrdenRepository eventos;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final OrdenProduccionService consultas;
    private final EventoOrdenService historial;
    private final ReservaMaterialRepository reservas;

    public FinalizacionOrdenService(OrdenProduccionRepository ordenes, EventoOrdenRepository eventos,
                                   PermisosService permisos, EntidadesJpa entidades,
                                   OrdenProduccionService consultas, EventoOrdenService historial,
                                   ReservaMaterialRepository reservas) {
        this.ordenes = ordenes;
        this.eventos = eventos;
        this.permisos = permisos;
        this.entidades = entidades;
        this.consultas = consultas;
        this.historial = historial;
        this.reservas = reservas;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrdenProduccionResponseDto finalizar(UUID ordenId, long revisionEsperada, JsonNode motivo) {
        if (revisionEsperada < 0) {
            throw new InvalidRequestException("La revisión de ejecución debe ser mayor o igual a cero.");
        }
        var orden = bloquearOrden(ordenId);
        var actor = verificarSupervisor(orden);
        long revisionActual = revisionEjecucion(ordenId);
        if (revisionEsperada != revisionActual) {
            throw new ConflictException("La ejecución de la orden cambió. Consultá el estado actual antes de finalizar.");
        }
        String anterior = orden.getEstado();
        boolean pausada = "PAUSADA".equals(anterior);
        if (!pausada && !"EN_PRODUCCION".equals(anterior)) {
            throw new ConflictException("Solo se puede finalizar una orden en producción o pausada.");
        }
        boolean sinMotivo = motivo == null || motivo.isNull();
        String texto = sinMotivo && !pausada ? null : motivoVisible(motivo);
        orden.setEstado(FINALIZADA);
        eventos.save(evento(orden, FINALIZAR, anterior, texto, actor));
        return consultas.toResponse(orden);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RevisionFinalOrdenResponseDto consultar(UUID ordenId) {
        var orden = consultas.ordenVisible(ordenId);
        var avance = consultas.obtenerAvance(orden);
        return revisar(orden, avance, justificacionVigente(ordenId, avance));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrdenProduccionResponseDto cerrar(UUID ordenId, CerrarOrdenRequestDto request) {
        var orden = bloquearOrden(ordenId);
        var actor = verificarSupervisor(orden);
        if (!FINALIZADA.equals(orden.getEstado())) {
            throw new ConflictException("Solo se puede cerrar una orden finalizada.");
        }
        var avance = consultas.obtenerAvance(orden);
        var justificacion = justificacionVigente(ordenId, avance);
        var diferencia = diferencia(avance);
        var control = controlCierre(orden, avance, estado(avance, diferencia, justificacion), actor.areas());
        if (!control.bloqueos().isEmpty()) {
            throw new ConflictException("La revisión de cierre tiene controles pendientes. Volvé a consultarla.");
        }
        if (avance.revision() != request.revisionEsperada()
                || !Objects.equals(avance.ultimaCorreccionId(), request.ultimaCorreccionIdEsperada())
                || !Objects.equals(entidades.id(justificacion), request.justificacionIdEsperada())) {
            throw new ConflictException("El resultado o la justificación cambiaron. Volvé a revisar antes de cerrar.");
        }

        orden.setEstado("CERRADA");
        var evento = evento(orden, CERRAR, FINALIZADA, null, actor);
        var detalle = JsonNodeFactory.instance.objectNode()
                .put("revision", avance.revision())
                .put("unidad", unidad(orden))
                .put("cantidadObjetivo", avance.cantidadObjetivo().toPlainString())
                .put("procesadas", avance.procesadas().toPlainString())
                .put("aceptadas", avance.aceptadas().toPlainString())
                .put("rechazadas", avance.rechazadas().toPlainString())
                .put("pendientes", avance.pendientes().toPlainString())
                .put("diferenciaAceptadas", diferencia.toPlainString());
        if (avance.ultimaCorreccionId() != null) detalle.put("ultimaCorreccionId", avance.ultimaCorreccionId().toString());
        if (justificacion != null) detalle.put("justificacionId", justificacion.getId().toString());
        evento.setDetalle(detalle);
        eventos.save(evento);
        return consultas.toResponse(orden);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrdenProduccionResponseDto cancelar(UUID ordenId, CancelarOrdenRequestDto request) {
        String motivo = motivoVisible(request.motivo());
        var orden = bloquearOrden(ordenId);
        var actor = verificarSupervisor(orden);
        String anterior = orden.getEstado();
        if (anterior == null || !CANCELABLES.contains(anterior)) {
            throw new ConflictException("El estado actual de la orden no permite cancelarla.");
        }
        if (!anterior.equals(request.estadoEsperado()) || revisionEjecucion(ordenId) != request.revisionEjecucionEsperada()
                || revisionProgramacion(ordenId) != request.revisionProgramacionEsperada()) {
            throw new ConflictException("La orden cambió. Consultá el estado actual antes de cancelarla.");
        }

        orden.setEstado("CANCELADA");
        var evento = evento(orden, CANCELAR, anterior, motivo, actor);
        var detalle = JsonNodeFactory.instance.objectNode();
        var ids = detalle.putArray("reservasPendientesIds");
        reservas.findAll(pendientes(ordenId), Sort.by("id")).stream().map(ReservaMaterial::getId)
                .map(UUID::toString).forEach(ids::add);
        evento.setDetalle(detalle);
        eventos.save(evento);
        return consultas.toResponse(orden);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RevisionFinalOrdenResponseDto justificar(UUID ordenId, JustificarResultadoOrdenRequestDto request) {
        String motivo = motivoVisible(request.motivo());
        var orden = bloquearOrden(ordenId);
        var actor = verificarSupervisor(orden);
        if (!FINALIZADA.equals(orden.getEstado())) {
            throw new ConflictException("La orden debe estar finalizada para justificar su resultado.");
        }

        var avance = consultas.obtenerAvance(orden);
        if (avance.revision() != request.revisionEsperada()
                || !Objects.equals(avance.ultimaCorreccionId(), request.ultimaCorreccionIdEsperada())) {
            throw new ConflictException("El resultado cambió. Consultá la revisión final antes de justificarlo.");
        }
        var diferencia = diferencia(avance);
        if (diferencia == null || diferencia.signum() == 0) {
            throw new ConflictException("Se requiere un resultado confirmado con diferencia respecto del objetivo.");
        }

        var previa = justificacionVigente(ordenId, avance);
        if (previa != null && motivo.equals(previa.getMotivo())
                && actor.usuarioId().equals(entidades.id(previa.getResponsable()))) {
            return revisar(orden, avance, previa);
        }
        if (!Objects.equals(entidades.id(previa), request.justificacionAnteriorId())) {
            throw new ConflictException("La justificación cambió. Consultá la revisión final antes de guardarla.");
        }

        var evento = evento(orden, JUSTIFICAR, FINALIZADA, motivo, actor);
        var detalle = JsonNodeFactory.instance.objectNode()
                .put("revision", avance.revision())
                .put("cantidadObjetivo", avance.cantidadObjetivo())
                .put("aceptadas", avance.aceptadas())
                .put("diferenciaAceptadas", diferencia);
        if (avance.ultimaCorreccionId() != null) {
            detalle.put("ultimaCorreccionId", avance.ultimaCorreccionId().toString());
        }
        evento.setDetalle(detalle);
        return revisar(orden, avance, eventos.save(evento));
    }

    private RevisionFinalOrdenResponseDto revisar(OrdenProduccion orden, AvanceOrdenResponseDto avance,
                                                  EventoOrden justificacion) {
        var finalizacion = eventos.findFirstByOrden_IdAndTipoOrderByOcurridoEnDescIdDesc(orden.getId(), FINALIZAR)
                .map(historial::toResponse).orElse(null);
        var diferencia = diferencia(avance);
        var estado = estado(avance, diferencia, justificacion);
        return new RevisionFinalOrdenResponseDto(orden.getEstado(), finalizacion, avance,
                unidad(orden), diferencia, estado, justificacion == null ? null : historial.toResponse(justificacion),
                controlCierre(orden, avance, estado, permisos.actorActual().areas()),
                revisionEjecucion(orden.getId()), revisionProgramacion(orden.getId()));
    }

    private static String unidad(OrdenProduccion orden) {
        var version = orden.getVersion();
        var producto = version == null ? null : version.getProducto();
        return producto == null ? null : producto.getUnidad();
    }

    private long revisionEjecucion(UUID ordenId) {
        return eventos.countByOrden_IdAndTipoIn(ordenId, EjecucionOrdenService.TIPOS_EVENTO);
    }

    private long revisionProgramacion(UUID ordenId) {
        return eventos.countByOrden_IdAndTipoIn(ordenId, ProgramacionOrdenService.TIPOS_EVENTO);
    }

    private ControlCierre controlCierre(OrdenProduccion orden, AvanceOrdenResponseDto avance, Estado estado,
                                       Set<UUID> areas) {
        var bloqueos = new ArrayList<BloqueoCierre>();
        if (!FINALIZADA.equals(orden.getEstado())) bloqueos.add(BloqueoCierre.ESTADO_NO_FINALIZADO);
        switch (estado) {
            case PENDIENTE_RESULTADO -> bloqueos.add(BloqueoCierre.RESULTADO_NO_CONFIRMADO);
            case OBJETIVO_NO_DISPONIBLE -> bloqueos.add(BloqueoCierre.OBJETIVO_NO_DISPONIBLE);
            case REQUIERE_JUSTIFICACION -> bloqueos.add(BloqueoCierre.JUSTIFICACION_REQUERIDA);
            case SIN_DIFERENCIA, JUSTIFICADA -> { }
        }
        if (avance.pendientes() != null && avance.pendientes().signum() > 0) {
            bloqueos.add(BloqueoCierre.UNIDADES_PENDIENTES);
        }
        var pendientes = pendientes(orden.getId());
        var alcance = ReservaMaterialRepository.visibles(areas);
        long visibles = reservas.count(pendientes.and(alcance));
        if (visibles > 0) bloqueos.add(BloqueoCierre.RESERVAS_PENDIENTES);
        if (reservas.exists(pendientes.and((raiz, consulta, criterios) ->
                criterios.not(alcance.toPredicate(raiz, consulta, criterios))))) {
            bloqueos.add(BloqueoCierre.RESERVAS_FUERA_DE_ALCANCE);
        }
        return new ControlCierre(visibles, List.copyOf(bloqueos));
    }

    private static Specification<ReservaMaterial> pendientes(UUID ordenId) {
        return ReservaMaterialRepository.pendientesDeOrden(ordenId, ContextoCalidadLote.RESERVAS_CERRADAS);
    }

    private EventoOrden justificacionVigente(UUID ordenId, AvanceOrdenResponseDto avance) {
        String correccion = Objects.toString(avance.ultimaCorreccionId(), "");
        return eventos.findFirstByOrden_IdAndTipoOrderByOcurridoEnDescIdDesc(ordenId, JUSTIFICAR)
                .filter(e -> e.getDetalle().path("revision").asLong() == avance.revision()
                        && e.getDetalle().path("ultimaCorreccionId").asText("").equals(correccion))
                .orElse(null);
    }

    private static BigDecimal diferencia(AvanceOrdenResponseDto avance) {
        return avance.estado() == AvanceOrdenResponseDto.EstadoAcumulado.CONFIRMADO && avance.cantidadObjetivo() != null
                ? avance.aceptadas().subtract(avance.cantidadObjetivo()) : null;
    }

    private static Estado estado(AvanceOrdenResponseDto avance, BigDecimal diferencia, EventoOrden justificacion) {
        if (avance.estado() != AvanceOrdenResponseDto.EstadoAcumulado.CONFIRMADO) return Estado.PENDIENTE_RESULTADO;
        if (diferencia == null) return Estado.OBJETIVO_NO_DISPONIBLE;
        if (diferencia.signum() == 0) return Estado.SIN_DIFERENCIA;
        return justificacion == null ? Estado.REQUIERE_JUSTIFICACION : Estado.JUSTIFICADA;
    }

    private OrdenProduccion bloquearOrden(UUID ordenId) {
        var areas = permisos.actorActual().areas();
        if (areas.isEmpty()) throw new ResourceNotFoundException(ordenId);
        return ordenes.bloquearVisible(ordenId, areas).orElseThrow(() -> new ResourceNotFoundException(ordenId));
    }

    private PermisosService.Actor verificarSupervisor(OrdenProduccion orden) {
        var actor = permisos.actorActualParaEscritura();
        if (!actor.roles().contains("SUPERVISION_PRODUCCION")) {
            throw new ForbiddenOperationException("Se requiere el rol de Supervisión de Producción.");
        }
        if (!actor.areas().contains(entidades.id(orden.getArea()))) {
            throw new ResourceNotFoundException(orden.getId());
        }
        return actor;
    }

    private EventoOrden evento(OrdenProduccion orden, String tipo, String anterior, String motivo,
                                PermisosService.Actor actor) {
        var evento = new EventoOrden();
        evento.setOrden(orden);
        evento.setTipo(tipo);
        evento.setEstadoAnterior(anterior);
        evento.setEstadoNuevo(orden.getEstado());
        evento.setMotivo(motivo);
        evento.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        evento.setOcurridoEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        return evento;
    }

    private static String motivoVisible(JsonNode motivo) {
        if (motivo == null || !motivo.isString()) {
            throw new InvalidRequestException("El motivo debe enviarse como texto.");
        }
        String texto = motivo.stringValue();
        if (texto.length() > 2000 || texto.indexOf(0) >= 0) {
            throw new InvalidRequestException("El motivo debe ser texto válido de hasta 2000 caracteres.");
        }
        return TextoVisible.exigir(texto, "motivo");
    }
}
