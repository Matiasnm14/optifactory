package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.EventoOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.response.EventoOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.FechasEjecucionOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.FechasEjecucionOrdenResponseDto.Pausa;
import edu.upb.optifacotry.repository.dto.response.HistorialOrdenEventoResponseDto;
import edu.upb.optifacotry.repository.entity.EventoOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.ReservaMaterial;
import edu.upb.optifacotry.repository.repos.EventoOrdenRepository;
import edu.upb.optifacotry.repository.repos.HistorialOrdenRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.ReservaMaterialRepository;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class EventoOrdenService {
    private static final List<String> EVENTOS_HISTORIAL = Stream.of(ProgramacionOrdenService.TIPOS_EVENTO,
            EjecucionOrdenService.TIPOS_EVENTO, List.of(FinalizacionOrdenService.FINALIZAR,
                    FinalizacionOrdenService.CERRAR, FinalizacionOrdenService.CANCELAR)).flatMap(List::stream).toList();

    private final EventoOrdenRepository repository;
    private final OrdenProduccionRepository ordenes;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final HistorialOrdenRepository historialOrden;
    private final ReservaMaterialRepository reservas;

    public EventoOrdenService(EventoOrdenRepository repository, OrdenProduccionRepository ordenes,
                              PermisosService permisos, EntidadesJpa entidades, HistorialOrdenRepository historialOrden,
                              ReservaMaterialRepository reservas) {
        this.repository = repository;
        this.ordenes = ordenes;
        this.permisos = permisos;
        this.entidades = entidades;
        this.historialOrden = historialOrden;
        this.reservas = reservas;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<EventoOrdenResponseDto> findAll(Pageable pageable) {
        return repository.findAll(filtroEventoVisible(), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public EventoOrdenResponseDto findById(UUID id) {
        var filtro = filtroEventoVisible();
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<EventoOrdenResponseDto> historialProgramacion(UUID ordenId, Pageable pageable) {
        return historial(ordenId, ProgramacionOrdenService.TIPOS_EVENTO, pageable,
                Sort.by(Sort.Direction.DESC, "ocurridoEn", "id"));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<EventoOrdenResponseDto> historialEjecucion(UUID ordenId, Pageable pageable) {
        return historial(ordenId, EjecucionOrdenService.TIPOS_EVENTO, pageable,
                Sort.by(Sort.Order.desc("ocurridoEn").nullsLast(), Sort.Order.desc("id")));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<HistorialOrdenEventoResponseDto> historialCompleto(UUID ordenId, Pageable solicitud) {
        var orden = ordenes.findOne(filtroOrdenVisible(ordenId))
                .orElseThrow(() -> new ResourceNotFoundException(ordenId));
        boolean supervisor = puedeConsultarJustificaciones(permisos.actorActual());
        var pagina = PageRequest.of(solicitud.getPageNumber(), Math.min(solicitud.getPageSize(), 100));
        return historialOrden.consultar(ordenId, entidades.id(orden.getArea()), ProgramacionOrdenService.TIPOS_EVENTO,
                EVENTOS_HISTORIAL, FinalizacionOrdenService.JUSTIFICAR,
                List.of(FinalizacionOrdenService.CERRAR, FinalizacionOrdenService.CANCELAR), supervisor, pagina)
                .map(e -> new HistorialOrdenEventoResponseDto(e.id(), e.fuente(), e.tipo(), e.ocurridoEn(),
                        e.responsableNombre(), e.estadoAnterior(), e.estadoNuevo(), e.motivo(), detalleVisible(e.tipo(), e.detalle())));
    }

    private Page<EventoOrdenResponseDto> historial(UUID ordenId, List<String> tipos, Pageable pageable, Sort orden) {
        verificarOrdenVisible(ordenId);
        var paginacion = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), orden);
        if (paginacion.getOffset() > Integer.MAX_VALUE) {
            return new PageImpl<>(List.of(), paginacion, repository.countByOrden_IdAndTipoIn(ordenId, tipos));
        }
        return repository.findByOrden_IdAndTipoIn(ordenId, tipos, paginacion)
                .map(evento -> toResponse(evento, evento.getResponsable() == null
                        ? null : evento.getResponsable().getNombre()));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FechasEjecucionOrdenResponseDto fechasEjecucion(UUID ordenId) {
        var orden = ordenes.findOne(filtroOrdenVisible(ordenId))
                .orElseThrow(() -> new ResourceNotFoundException(ordenId));
        var fechas = repository.fechasDeEjecucion(ordenId).stream()
                .collect(Collectors.toMap(EventoOrden::getTipo, Function.identity()));
        var inicio = fechas.get("INICIAR");
        var pausa = fechas.get("PAUSAR");
        var reanudacion = fechas.get("REANUDAR");
        return new FechasEjecucionOrdenResponseDto(
                inicio == null ? null : inicio.getOcurridoEn(),
                pausa == null ? null : new Pausa(pausa.getOcurridoEn(), pausa.getMotivo()),
                reanudacion == null ? null : reanudacion.getOcurridoEn(),
                repository.countByOrden_IdAndTipoIn(ordenId, EjecucionOrdenService.TIPOS_EVENTO),
                orden.getEstado());
    }

    private void verificarOrdenVisible(UUID ordenId) {
        if (!ordenes.exists(filtroOrdenVisible(ordenId))) {
            throw new ResourceNotFoundException(ordenId);
        }
    }

    private Specification<EventoOrden> filtroEventoVisible() {
        var actor = permisos.actorActual();
        var filtro = EventoOrdenRepository.visibles(actor.areas());
        if (puedeConsultarJustificaciones(actor)) {
            return filtro;
        }
        return filtro.and((raiz, consulta, criterios) -> {
            var tipo = raiz.get("tipo");
            return criterios.or(tipo.isNull(), criterios.notEqual(tipo, FinalizacionOrdenService.JUSTIFICAR));
        });
    }

    private static boolean puedeConsultarJustificaciones(PermisosService.Actor actor) {
        return actor.roles().contains("SUPERVISION_PRODUCCION");
    }

    private Specification<OrdenProduccion> filtroOrdenVisible(UUID ordenId) {
        return OrdenProduccionRepository.visibles(permisos.actorActual().areas())
                .and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), ordenId));
    }

    @PreAuthorize("denyAll()")
    public EventoOrdenResponseDto create(EventoOrdenRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public EventoOrdenResponseDto update(UUID id, EventoOrdenRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    EventoOrdenResponseDto toResponse(EventoOrden entity) {
        return toResponse(entity, null);
    }

    private EventoOrdenResponseDto toResponse(EventoOrden entity, String responsableNombre) {
        return new EventoOrdenResponseDto(
            entity.getId(),
            entidades.id(entity.getOrden()),
            entity.getTipo(),
            entity.getEstadoAnterior(),
            entity.getEstadoNuevo(),
            entity.getMotivo(),
            detalleVisible(entity.getTipo(), entity.getDetalle()),
            entidades.id(entity.getResponsable()),
            entity.getOcurridoEn(),
            responsableNombre
        );
    }

    private JsonNode detalleVisible(String tipo, JsonNode detalle) {
        if (detalle == null || (!FinalizacionOrdenService.CERRAR.equals(tipo) && !FinalizacionOrdenService.CANCELAR.equals(tipo))) {
            return detalle;
        }
        var actor = permisos.actorActual();
        var supervisor = puedeConsultarJustificaciones(actor);
        if (FinalizacionOrdenService.CERRAR.equals(tipo)) {
            if (supervisor) return detalle;
            var resumen = (ObjectNode) detalle.deepCopy();
            resumen.remove(List.of("justificacionId", "ultimaCorreccionId"));
            return resumen;
        }
        if (!supervisor) return null;

        var ids = detalle.path("reservasPendientesIds").valueStream()
                .map(nodo -> UUID.fromString(nodo.asText())).toList();
        var resumen = JsonNodeFactory.instance.objectNode();
        var visibles = resumen.putArray("reservasPendientesIds");
        if (!ids.isEmpty()) {
            var filtro = ReservaMaterialRepository.visibles(actor.areas())
                    .and((raiz, consulta, criterios) -> raiz.get("id").in(ids));
            reservas.findAll(filtro, Sort.by("id")).stream().map(ReservaMaterial::getId)
                    .map(UUID::toString).forEach(visibles::add);
        }
        return resumen;
    }
}
