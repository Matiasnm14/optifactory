package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.DecisionReposicionRequestDto;
import edu.upb.optifacotry.repository.dto.request.SolicitudReposicionRequestDto;
import edu.upb.optifacotry.repository.dto.response.SolicitudReposicionResponseDto;
import edu.upb.optifacotry.repository.entity.Area;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.SolicitudReposicion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.SolicitudReposicionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;

@Service
public class SolicitudReposicionService {

    private final SolicitudReposicionRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public SolicitudReposicionService(SolicitudReposicionRepository repository,
                                      PermisosService permisos,
                                      EntidadesJpa entidades) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<SolicitudReposicionResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                SolicitudReposicionRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public SolicitudReposicionResponseDto findById(UUID id) {
        var filtro = SolicitudReposicionRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public SolicitudReposicionResponseDto create(SolicitudReposicionRequestDto request) {
        var actor = permisos.actorActual();
        SolicitudReposicion entidad = new SolicitudReposicion();
        // Igual que en reservas, tomar la orden antes del artículo para evitar una espera circular.
        var orden = request.ordenId() == null ? null : entidades.bloquear(OrdenProduccion.class, request.ordenId());
        var articulo = entidades.bloquear(Articulo.class, request.articuloId());
        if (!Boolean.TRUE.equals(articulo.getActivo())) {
            throw new InvalidRequestException("El artículo debe estar activo.");
        }
        if (orden != null) {
            UUID area = entidades.id(orden.getArea());
            AmbitoAreas.verificar(actor.areas(), () -> AmbitoAreas.presentes(area));
            if (request.areaId() != null && !request.areaId().equals(area)) {
                throw new InvalidRequestException("El área no corresponde a la orden.");
            }
            if (!repository.requiereMaterial(orden.getId(), entidades.id(orden.getVersion()), articulo.getId())) {
                throw new InvalidRequestException("La orden no requiere este artículo.");
            }
            entidad.setOrden(orden);
        } else {
            entidad.setArea(areaSolicitud(request.areaId(), actor.areas()));
        }
        entidad.setArticulo(articulo);
        entidad.setCantidad(request.cantidad());
        entidad.setMotivo(TextoVisible.exigir(request.motivo(), "motivo"));
        entidad.setSolicitante(entidades.referencia(Usuario.class, actor.usuarioId()));
        entidad.setCreadaEn(Instant.now());
        entidad.setEstado("PENDIENTE");
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public SolicitudReposicionResponseDto decidir(UUID id, DecisionReposicionRequestDto request) {
        var actor = permisos.actorActual();
        var solicitud = entidades.bloquear(SolicitudReposicion.class, id);
        var orden = solicitud.getOrden();
        if (orden != null) {
            entidades.refrescarParaLectura(orden);
        }
        var area = orden == null ? solicitud.getArea() : orden.getArea();
        AmbitoAreas.verificar(actor.areas(), () -> AmbitoAreas.presentes(entidades.id(area)));
        String mensaje = mensajeConciliacion(solicitud);
        if (mensaje != null) {
            throw new ConflictException(mensaje);
        }
        if (!"PENDIENTE".equals(solicitud.getEstado())) {
            throw new ConflictException("Solo se puede decidir una solicitud pendiente.");
        }
        boolean rechazo = request.decision() == DecisionReposicionRequestDto.Decision.RECHAZAR;
        String motivo = request.justificacion();
        solicitud.setJustificacion(rechazo || TextoVisible.tieneContenido(motivo)
                ? TextoVisible.exigir(motivo, "justificación") : null);
        solicitud.setEstado(rechazo ? "RECHAZADA" : "APROBADA");
        solicitud.setDecision(request.decision().name());
        solicitud.setDecididoPor(entidades.referencia(Usuario.class, actor.usuarioId()));
        solicitud.setDecididoEn(Instant.now());
        repository.flush();
        entidades.refrescar(solicitud);
        return toResponse(solicitud);
    }

    private Area areaSolicitud(UUID solicitada, Set<UUID> areas) {
        if (solicitada == null && areas.size() > 1) {
            throw new InvalidRequestException("Selecciona el área de la solicitud.");
        }
        UUID id = solicitada != null ? solicitada : areas.stream().findFirst().orElse(null);
        AmbitoAreas.verificar(areas, () -> AmbitoAreas.presentes(id));
        var area = entidades.bloquear(Area.class, id);
        if (!Boolean.TRUE.equals(area.getActivo())) {
            throw new InvalidRequestException("El área debe estar activa.");
        }
        return area;
    }

    // V46 conserva las filas anteriores, pero exige datos completos en cualquier actualización.
    private String mensajeConciliacion(SolicitudReposicion solicitud) {
        if (!"PENDIENTE".equals(solicitud.getEstado())) {
            return null;
        }
        var campos = new ArrayList<String>();
        if (solicitud.getArticulo() == null) campos.add("artículo");
        if (solicitud.getCantidadNoFinita() != null) {
            campos.add("cantidad no finita (" + solicitud.getCantidadNoFinita() + ")");
        } else if (solicitud.getCantidad() == null || solicitud.getCantidad().signum() <= 0) {
            campos.add("cantidad positiva");
        }
        if (!TextoVisible.tieneContenido(solicitud.getMotivo())) campos.add("motivo");
        if (solicitud.getSolicitante() == null) campos.add("solicitante");
        if (solicitud.getCreadaEn() == null) campos.add("fecha de creación");
        if (solicitud.getDecision() != null || solicitud.getJustificacion() != null
                || solicitud.getDecididoPor() != null || solicitud.getDecididoEn() != null) {
            campos.add("datos de decisión incompatibles con el estado pendiente");
        }
        return campos.isEmpty() ? null : "Pendiente de conciliación. Faltan datos o hay valores inválidos en "
                + String.join(", ", campos) + ".";
    }

    private SolicitudReposicionResponseDto toResponse(SolicitudReposicion entity) {
        String mensaje = mensajeConciliacion(entity);
        return new SolicitudReposicionResponseDto(
            entity.getId(),
            entidades.id(entity.getArticulo()),
            entity.getCantidad(),
            entity.getCantidadNoFinita(),
            entity.getMotivo(),
            entidades.id(entity.getOrden()),
            entidades.id(entity.getOrden() == null ? entity.getArea() : entity.getOrden().getArea()),
            entidades.id(entity.getSolicitante()),
            entity.getCreadaEn(),
            mensaje == null ? entity.getEstado() : "PENDIENTE_CONCILIACION",
            entity.getDecision(),
            entity.getJustificacion(),
            entidades.id(entity.getDecididoPor()),
            entity.getDecididoEn(),
            mensaje
        );
    }
}
