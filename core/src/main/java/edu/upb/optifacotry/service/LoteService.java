package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.LoteRequestDto;
import edu.upb.optifacotry.repository.dto.response.LoteResponseDto;
import edu.upb.optifacotry.repository.entity.Area;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.repos.LoteRepository;
import edu.upb.optifacotry.repository.repos.BloqueoLoteRepository;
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

    private final LoteRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final MovimientoInventarioRepository movimientos;
    private final BloqueoLoteRepository bloqueos;
    private final ContextoCalidadLote contextoCalidad;

    public LoteService(LoteRepository repository, PermisosService permisos, EntidadesJpa entidades,
                       MovimientoInventarioRepository movimientos, BloqueoLoteRepository bloqueos,
                       ContextoCalidadLote contextoCalidad) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.movimientos = movimientos;
        this.bloqueos = bloqueos;
        this.contextoCalidad = contextoCalidad;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD')")
    @Transactional(readOnly = true)
    public Page<LoteResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                LoteRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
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
        verificarAreas(entidad, actor.areas());
        boolean conMovimientos = movimientos.existsByLote_Id(id);
        boolean conBloqueos = bloqueos.existsByLote_Id(id);
        if (!Objects.equals(entidades.id(entidad.getArticulo()), request.articuloId()) && (conMovimientos || conBloqueos)) {
            throw new ConflictException("El lote conserva su artículo después de registrar movimientos o bloqueos.");
        }
        if ((conMovimientos || conBloqueos) && (!Objects.equals(entidades.id(entidad.getArea()), request.areaId())
                || !Objects.equals(entidades.id(entidad.getOperacionOrigen()), request.operacionOrigenId()))) {
            throw new ConflictException("El lote conserva su área y origen después de registrar movimientos o bloqueos.");
        }
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        repository.flush();
        entidades.refrescar(entidad);
        return toResponse(entidad);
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
