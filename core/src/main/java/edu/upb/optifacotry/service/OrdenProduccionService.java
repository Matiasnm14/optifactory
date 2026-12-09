package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.CrearOrdenProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.OrdenProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.OrdenProduccionRequestDto.CampoProgramacion;
import edu.upb.optifacotry.repository.dto.response.OrdenProduccionResponseDto;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.Producto;
import edu.upb.optifacotry.repository.entity.Turno;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.VersionProducto;
import edu.upb.optifacotry.repository.repos.AreaRepository;
import edu.upb.optifacotry.repository.repos.OperacionOrdenRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.RegistroProduccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class OrdenProduccionService {

    private static final String ESTADO_INICIAL = "BORRADOR";

    private final OrdenProduccionRepository repository;
    private final AreaRepository areas;
    private final RegistroProduccionRepository registros;
    private final OperacionOrdenRepository operaciones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public OrdenProduccionService(OrdenProduccionRepository repository,
                                  AreaRepository areas,
                                  RegistroProduccionRepository registros,
                                  OperacionOrdenRepository operaciones,
                                  PermisosService permisos,
                                  EntidadesJpa entidades) {
        this.repository = repository;
        this.areas = areas;
        this.registros = registros;
        this.operaciones = operaciones;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<OrdenProduccionResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                OrdenProduccionRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public OrdenProduccionResponseDto findById(UUID id) {
        var filtro = OrdenProduccionRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public OrdenProduccionResponseDto create(CrearOrdenProduccionRequestDto request) {
        var actor = permisos.actorActual();
        verificarArea(actor.areas(), request.areaId());
        var area = areas.findById(request.areaId())
                .orElseThrow(() -> new ResourceNotFoundException(request.areaId()));
        var version = versionActiva(request.versionId());

        OrdenProduccion entidad = new OrdenProduccion();
        entidad.setArea(area);
        entidad.setVersion(version);
        entidad.setCantidadObjetivo(request.cantidadObjetivo());
        entidad.setFechaObjetivo(request.fechaObjetivo());
        entidad.setCodigo(String.format(Locale.ROOT, "OP-%06d", repository.siguienteNumeroCodigo()));
        entidad.setEstado(ESTADO_INICIAL);
        entidad.setCreadoPor(entidades.referencia(Usuario.class, actor.usuarioId()));
        entidad.setCreadoEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        return toResponse(repository.saveAndFlush(entidad));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public OrdenProduccionResponseDto update(UUID id, OrdenProduccionRequestDto request) {
        var actor = permisos.actorActual();
        OrdenProduccion entidad = entidades.bloquear(OrdenProduccion.class, id);
        UUID areaId = entidades.id(entidad.getArea());
        verificarArea(actor.areas(), areaId);
        actualizarDatosEditables(request, entidad);
        UUID lineaId = request.getLineaId();
        if (lineaId != null && !lineaId.equals(entidades.id(entidad.getLinea()))) {
            entidad.setLinea(lineaParaArea(lineaId, areaId));
        }
        repository.flush();
        entidades.refrescar(entidad);
        return toResponse(entidad);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public void delete(UUID id) {
        var actor = permisos.actorActual();
        OrdenProduccion entidad = entidades.bloquear(OrdenProduccion.class, id);
        verificarArea(actor.areas(), entidades.id(entidad.getArea()));
        repository.delete(entidad);
        repository.flush();
    }

    private void verificarArea(Set<UUID> autorizadas, UUID areaId) {
        AmbitoAreas.verificar(autorizadas, () -> AmbitoAreas.presentes(areaId));
    }

    private VersionProducto versionActiva(UUID versionId) {
        var version = entidades.bloquear(VersionProducto.class, versionId);
        UUID productoId = entidades.id(version.getProducto());
        if (productoId == null || !Boolean.TRUE.equals(entidades.bloquear(Producto.class, productoId).getActivo())) {
            throw new InvalidRequestException("La versión debe pertenecer a un producto activo.");
        }
        return version;
    }

    private Linea lineaParaArea(UUID lineaId, UUID areaId) {
        var linea = entidades.bloquear(Linea.class, lineaId);
        if (!areaId.equals(entidades.id(linea.getArea()))) {
            throw new ForbiddenOperationException("La línea debe pertenecer al área de la orden.");
        }
        RecursosActivos.verificarLineaActiva(linea);
        return linea;
    }

    private void actualizarDatosEditables(OrdenProduccionRequestDto request, OrdenProduccion entity) {
        if (request.getVersionId() != null && !request.getVersionId().equals(entidades.id(entity.getVersion()))) {
            if (registros.existsByOperacionOrden_Orden_Id(entity.getId())) {
                throw new ConflictException("No se puede cambiar la versión del producto de una orden con avances registrados.");
            }
            if (operaciones.tieneOperacionesDeOtraVersion(entity.getId(), request.getVersionId())) {
                throw new ConflictException("La nueva versión no coincide con las operaciones de producto asignadas a la orden.");
            }
            entity.setVersion(versionActiva(request.getVersionId()));
        }
        if (request.getCantidadObjetivo() != null) {
            if (request.getCantidadObjetivo().signum() <= 0) {
                throw new InvalidRequestException("La cantidad objetivo debe ser mayor que cero.");
            }
            entity.setCantidadObjetivo(request.getCantidadObjetivo());
        }
        if (request.getFechaObjetivo() != null) {
            entity.setFechaObjetivo(request.getFechaObjetivo());
        }
        if (request.incluye(CampoProgramacion.PRIORIDAD)) {
            entity.setPrioridad(request.getPrioridad());
        }
        if (request.incluye(CampoProgramacion.TURNO)) {
            entity.setTurno(entidades.referencia(Turno.class, request.getTurnoId()));
        }
        if (request.incluye(CampoProgramacion.INICIO)) {
            entity.setInicioProgramado(request.getInicioProgramado());
        }
        if (request.incluye(CampoProgramacion.FIN)) {
            entity.setFinProgramado(request.getFinProgramado());
        }
        if (request.incluye(CampoProgramacion.PROGRAMADO_POR)) {
            entity.setProgramadoPor(entidades.referencia(Usuario.class, request.getProgramadoPor()));
        }
        if (request.incluye(CampoProgramacion.PROGRAMADO_EN)) {
            entity.setProgramadoEn(request.getProgramadoEn());
        }
    }

    private OrdenProduccionResponseDto toResponse(OrdenProduccion entity) {
        return new OrdenProduccionResponseDto(
            entity.getId(),
            entity.getCodigo(),
            entidades.id(entity.getVersion()),
            entity.getCantidadObjetivo(),
            entity.getPrioridad(),
            entity.getFechaObjetivo(),
            entity.getEstado(),
            entidades.id(entity.getArea()),
            entidades.id(entity.getLinea()),
            entidades.id(entity.getTurno()),
            entity.getInicioProgramado(),
            entity.getFinProgramado(),
            entidades.id(entity.getProgramadoPor()),
            entity.getProgramadoEn(),
            entidades.id(entity.getCreadoPor()),
            entity.getCreadoEn()
        );
    }
}
