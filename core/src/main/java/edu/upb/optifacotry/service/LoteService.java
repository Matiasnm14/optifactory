package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.LoteRequestDto;
import edu.upb.optifacotry.repository.dto.response.LoteResponseDto;
import edu.upb.optifacotry.repository.entity.Area;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.repos.LoteRepository;
import edu.upb.optifacotry.repository.repos.BloqueoLoteRepository;
import edu.upb.optifacotry.repository.repos.DetalleRecepcionRepository;
import edu.upb.optifacotry.repository.repos.MovimientoInventarioRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class LoteService {
    // Mismos caracteres de borde que String.trim() de JavaScript en lotLabel.
    private static final String ESPACIOS_SELECTOR = " \t\n\u000B\f\r\u00A0\u1680\u2000\u2001\u2002\u2003\u2004"
            + "\u2005\u2006\u2007\u2008\u2009\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF";

    private final LoteRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final MovimientoInventarioRepository movimientos;
    private final BloqueoLoteRepository bloqueos;
    private final DetalleRecepcionRepository detallesRecepcion;
    private final ContextoCalidadLote contextoCalidad;
    private final AuditoriaCambioService auditoria;

    public LoteService(LoteRepository repository, PermisosService permisos, EntidadesJpa entidades,
                       MovimientoInventarioRepository movimientos, BloqueoLoteRepository bloqueos,
                       ContextoCalidadLote contextoCalidad, AuditoriaCambioService auditoria,
                       DetalleRecepcionRepository detallesRecepcion) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.movimientos = movimientos;
        this.bloqueos = bloqueos;
        this.detallesRecepcion = detallesRecepcion;
        this.contextoCalidad = contextoCalidad;
        this.auditoria = auditoria;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD')")
    @Transactional(readOnly = true)
    public Page<LoteResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                LoteRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD')")
    @Transactional(readOnly = true)
    public Page<LoteRepository.Opcion> opciones(String texto, Pageable pagina) {
        var areas = permisos.actorActual().areas();
        return areas.isEmpty() ? Page.empty(pagina) : repository.opciones(areas, texto, ESPACIOS_SELECTOR, pagina);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD')")
    @Transactional(readOnly = true)
    public LoteResponseDto findById(UUID id) {
        var filtro = LoteRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public LoteResponseDto create(LoteRequestDto request) {
        var actor = permisos.actorActual();
        Lote entidad = new Lote();
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public LoteResponseDto update(UUID id, LoteRequestDto request) {
        var actor = permisos.actorActual();
        Lote entidad = entidades.bloquear(Lote.class, id);
        if (entidad.getOperacionOrigen() == null && entidad.getArea() == null && request.areaId() != null) {
            return asignarAreaInicial(entidad, request, actor.areas());
        }
        verificarAreas(entidad, actor.areas());
        if (soloArea(request)) {
            if (!request.areaId().equals(entidades.id(entidad.getArea()))) {
                throw new ConflictException("La asignación inicial es para lotes sin área ni operación de origen.");
            }
            return toResponse(entidad);
        }
        boolean tieneHistorial = movimientos.existsByLote_Id(id) || bloqueos.existsByLote_Id(id)
                || detallesRecepcion.existsByLote_Id(id);
        if (!Objects.equals(entidades.id(entidad.getArticulo()), request.articuloId()) && tieneHistorial) {
            throw new ConflictException("El lote conserva su artículo después de registrar recepciones, movimientos o bloqueos.");
        }
        if (tieneHistorial && (!Objects.equals(entidades.id(entidad.getArea()), request.areaId())
                || !Objects.equals(entidades.id(entidad.getOperacionOrigen()), request.operacionOrigenId()))) {
            throw new ConflictException("El lote conserva su área y origen después de registrar recepciones, movimientos o bloqueos.");
        }
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        repository.flush();
        entidades.refrescar(entidad);
        return toResponse(entidad);
    }

    private LoteResponseDto asignarAreaInicial(Lote lote, LoteRequestDto request, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> AmbitoAreas.presentes(request.areaId()));
        var anterior = toResponse(lote);
        if (!soloArea(request) && (request.operacionOrigenId() != null
                || !Objects.equals(request.articuloId(), anterior.articuloId())
                || !Objects.equals(request.codigo(), anterior.codigo())
                || !Objects.equals(request.fecha(), anterior.fecha())
                || !Objects.equals(request.vencimiento(), anterior.vencimiento()))) {
            throw new ConflictException("La asignación inicial solo permite indicar el área del lote.");
        }
        if (detallesRecepcion.existsByLote_IdAndRecepcion_Area_IdIsNotNullAndRecepcion_Area_IdNot(
                lote.getId(), request.areaId())) {
            throw new ConflictException("El área del lote debe coincidir con sus recepciones registradas.");
        }
        lote.setArea(entidades.referencia(Area.class, request.areaId()));
        repository.flush();
        var respuesta = toResponse(lote);
        auditoria.auditarCambioDeCatalogo("lotes", lote.getId(), "ASIGNAR_AREA", anterior, respuesta);
        return respuesta;
    }

    private static boolean soloArea(LoteRequestDto request) {
        return request.areaId() != null && request.articuloId() == null && request.operacionOrigenId() == null
                && request.codigo() == null && request.fecha() == null && request.vencimiento() == null;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public void delete(UUID id) {
        var actor = permisos.actorActual();
        Lote entidad = entidades.bloquear(Lote.class, id);
        verificarAreas(entidad, actor.areas());
        repository.delete(entidad);
        repository.flush();
    }

    private void verificarAreas(Lote entidad, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> AmbitoAreas.presentes(contextoCalidad.area(entidad)));
    }

    private void applyRequest(LoteRequestDto request, Lote entity) {
        if (request.areaId() != null && request.operacionOrigenId() != null) {
            throw new InvalidRequestException("Un lote producido hereda el área de su orden de origen.");
        }
        entity.setArticulo(entidades.referencia(Articulo.class, request.articuloId()));
        entity.setCodigo(request.codigo());
        entity.setFecha(request.fecha());
        entity.setVencimiento(request.vencimiento());
        entity.setOperacionOrigen(entidades.referencia(OperacionOrden.class, request.operacionOrigenId()));
        entity.setArea(entidades.referencia(Area.class, request.areaId()));
    }

    private LoteResponseDto toResponse(Lote entity) {
        return new LoteResponseDto(
            entity.getId(),
            entidades.id(entity.getArticulo()),
            entity.getCodigo(),
            entity.getFecha(),
            entity.getVencimiento(),
            entidades.id(entity.getOperacionOrigen()),
            contextoCalidad.area(entity)
        );
    }
}
