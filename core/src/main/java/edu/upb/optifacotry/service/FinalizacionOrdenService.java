package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.JustificarResultadoOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.response.AvanceOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.OrdenProduccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.RevisionFinalOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.RevisionFinalOrdenResponseDto.Estado;
import edu.upb.optifacotry.repository.entity.EventoOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Service
@PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
public class FinalizacionOrdenService {
    private static final String FINALIZADA = "FINALIZADA";
    private static final String FINALIZAR = "FINALIZAR";
    private static final String JUSTIFICAR = "JUSTIFICAR_RESULTADO_FINAL";

    private final OrdenProduccionRepository ordenes;
    private final EventoOrdenRepository eventos;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final OrdenProduccionService consultas;
    private final EventoOrdenService historial;

    public FinalizacionOrdenService(OrdenProduccionRepository ordenes, EventoOrdenRepository eventos,
                                   PermisosService permisos, EntidadesJpa entidades,
                                   OrdenProduccionService consultas, EventoOrdenService historial) {
        this.ordenes = ordenes;
        this.eventos = eventos;
        this.permisos = permisos;
        this.entidades = entidades;
        this.consultas = consultas;
        this.historial = historial;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrdenProduccionResponseDto finalizar(UUID ordenId, long revisionEsperada, JsonNode motivo) {
        if (revisionEsperada < 0) {
            throw new InvalidRequestException("La revisión de ejecución debe ser mayor o igual a cero.");
        }
        var orden = bloquearOrden(ordenId);
        var actor = verificarSupervisor(orden);
        long revisionActual = eventos.countByOrden_IdAndTipoIn(ordenId, EjecucionOrdenService.TIPOS_EVENTO);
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
        var version = orden.getVersion();
        var producto = version == null ? null : version.getProducto();
        return new RevisionFinalOrdenResponseDto(orden.getEstado(), finalizacion, avance,
                producto == null ? null : producto.getUnidad(), diferencia, estado(avance, diferencia, justificacion),
                justificacion == null ? null : historial.toResponse(justificacion));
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
        evento.setEstadoNuevo(FINALIZADA);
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
