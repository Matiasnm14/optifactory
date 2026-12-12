package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.AlertaRequestDto;
import edu.upb.optifacotry.repository.dto.response.AccionAlertaResponseDto;
import edu.upb.optifacotry.repository.dto.response.AlertaResponseDto;
import edu.upb.optifacotry.repository.entity.AccionAlerta;
import edu.upb.optifacotry.repository.entity.Alerta;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AccionAlertaRepository;
import edu.upb.optifacotry.repository.repos.AlertaRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

@Service
public class AlertaService {
    private static final String ABIERTA = "ABIERTA";
    private static final String RECONOCIDA = "RECONOCIDA";
    private static final String CERRADA = "CERRADA";

    private final AlertaRepository alertas;
    private final AccionAlertaRepository acciones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public AlertaService(AlertaRepository alertas, AccionAlertaRepository acciones,
                         PermisosService permisos, EntidadesJpa entidades) {
        this.alertas = alertas;
        this.acciones = acciones;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneCuentaActiva()")
    @Transactional(readOnly = true)
    public Page<AlertaResponseDto> findAll(Pageable pageable) {
        return alertas.findAll(visibles(permisos.actorActual()), pageable).map(this::respuesta);
    }

    @PreAuthorize("@permisosService.tieneCuentaActiva()")
    @Transactional(readOnly = true)
    public AlertaResponseDto findById(UUID id) {
        return respuesta(buscarVisible(id));
    }

    @PreAuthorize("@permisosService.tieneCuentaActiva()")
    @Transactional(readOnly = true)
    public Page<AccionAlertaResponseDto> historial(UUID id, Pageable pageable) {
        buscarVisible(id);
        return acciones.findByAlertaId(id, pageable).map(this::respuesta);
    }

    @PreAuthorize("@permisosService.tieneCuentaActiva()")
    @Transactional
    public AlertaResponseDto reconocer(UUID id) {
        var alerta = bloquearVisible(id);
        if (ABIERTA.equals(alerta.getEstado())) {
            alerta.setEstado(RECONOCIDA);
            alerta.setReconocidoPor(responsable());
            alerta.setReconocidoEn(Instant.now());
        } else if (alerta.getReconocidoEn() == null) {
            throw new ConflictException("La alerta no admite reconocimiento en su estado actual.");
        }
        return respuesta(alerta);
    }

    @PreAuthorize("@permisosService.tieneCuentaActiva()")
    @Transactional
    public AccionAlertaResponseDto registrarAccion(UUID id, String descripcion) {
        var alerta = bloquearVisible(id);
        verificarReconocida(alerta);
        var accion = new AccionAlerta();
        accion.setAlerta(alerta);
        accion.setDescripcion(descripcion.strip());
        accion.setResponsable(responsable());
        accion.setRealizadaEn(Instant.now());
        return respuesta(acciones.save(accion));
    }

    @PreAuthorize("@permisosService.tieneCuentaActiva()")
    @Transactional
    public AlertaResponseDto cerrar(UUID id, String resultado) {
        var alerta = bloquearVisible(id);
        resultado = resultado.strip();
        if (CERRADA.equals(alerta.getEstado()) && resultado.equals(alerta.getResultadoCierre())) {
            return respuesta(alerta);
        }
        verificarReconocida(alerta);
        alerta.setEstado(CERRADA);
        alerta.setCerradoPor(responsable());
        alerta.setCerradoEn(Instant.now());
        alerta.setResultadoCierre(resultado);
        return respuesta(alerta);
    }

    @PreAuthorize("denyAll()")
    public AlertaResponseDto create(AlertaRequestDto request) {
        throw new ForbiddenOperationException("Las alertas se generan a partir de eventos.");
    }

    @PreAuthorize("denyAll()")
    public AlertaResponseDto update(UUID id, AlertaRequestDto request) {
        throw new ForbiddenOperationException("Usa las operaciones de atención de la alerta.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("El historial de alertas se conserva.");
    }

    private Specification<Alerta> visibles(PermisosService.Actor actor) {
        var origenes = Arrays.stream(TipoAlerta.values())
                .filter(tipo -> tipo.destinatarios.stream().anyMatch(actor.roles()::contains))
                .map(TipoAlerta::name).toList();
        return (raiz, consulta, criterios) -> {
            if (actor.areas().isEmpty() || origenes.isEmpty()) {
                return criterios.disjunction();
            }
            return criterios.and(raiz.get("area").get("id").in(actor.areas()), raiz.get("origen").in(origenes));
        };
    }

    private Alerta buscarVisible(UUID id) {
        return alertas.findOne(visibles(permisos.actorActual())
                .and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    private Alerta bloquearVisible(UUID id) {
        var filtro = visibles(permisos.actorActual())
                .and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id));
        if (!alertas.exists(filtro)) {
            throw new ResourceNotFoundException(id);
        }
        return entidades.bloquear(Alerta.class, id);
    }

    private void verificarReconocida(Alerta alerta) {
        if (!RECONOCIDA.equals(alerta.getEstado())) {
            throw new ConflictException("La alerta debe estar reconocida y pendiente de cierre.");
        }
    }

    private Usuario responsable() {
        return entidades.referencia(Usuario.class, permisos.actorActual().usuarioId());
    }

    private AlertaResponseDto respuesta(Alerta alerta) {
        return new AlertaResponseDto(alerta.getId(), entidades.id(alerta.getArea()), alerta.getOrigen(),
                entidades.id(alerta.getMaquina()), entidades.id(alerta.getLinea()), entidades.id(alerta.getOrden()),
                entidades.id(alerta.getArticulo()), entidades.id(alerta.getLote()), alerta.getDetalle(),
                alerta.getGravedad(), alerta.getEstado(), alerta.getCreadaEn(),
                entidades.id(alerta.getReconocidoPor()), alerta.getReconocidoEn(), entidades.id(alerta.getCerradoPor()),
                alerta.getCerradoEn(), alerta.getResultadoCierre());
    }

    private AccionAlertaResponseDto respuesta(AccionAlerta accion) {
        return new AccionAlertaResponseDto(accion.getId(), entidades.id(accion.getAlerta()), accion.getDescripcion(),
                entidades.id(accion.getResponsable()), accion.getRealizadaEn());
    }
}
