package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.MaterialRequeridoRequestDto;
import edu.upb.optifacotry.repository.dto.response.MaterialRequeridoResponseDto;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.MaterialRequerido;
import edu.upb.optifacotry.repository.entity.OperacionProducto;
import edu.upb.optifacotry.repository.repos.DisposicionLoteRepository;
import edu.upb.optifacotry.repository.repos.MaterialRequeridoRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class MaterialRequeridoService {

    private final MaterialRequeridoRepository repository;
    private final DisposicionLoteRepository disposiciones;
    private final EntidadesJpa entidades;
    private final AuditoriaCambioService auditoria;

    public MaterialRequeridoService(MaterialRequeridoRepository repository, DisposicionLoteRepository disposiciones,
                                    EntidadesJpa entidades, AuditoriaCambioService auditoria) {
        this.repository = repository;
        this.disposiciones = disposiciones;
        this.entidades = entidades;
        this.auditoria = auditoria;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'CALIDAD', 'INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<MaterialRequeridoResponseDto> findAll(UUID operacionId, Pageable pageable) {
        var materiales = operacionId == null
                ? repository.findAll(pageable)
                : repository.findByOperacion_Id(operacionId, pageable);
        return materiales.map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'CALIDAD', 'INVENTARIO')")
    @Transactional(readOnly = true)
    public MaterialRequeridoResponseDto findById(UUID id) {
        return repository.findById(id).map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public MaterialRequeridoResponseDto create(MaterialRequeridoRequestDto request) {
        MaterialRequerido entidad = new MaterialRequerido();
        applyRequest(request, entidad);
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        var respuesta = toResponse(guardada);
        auditoria.auditarCambioDeCatalogo("materiales_requeridos", respuesta.id(), "CREAR", null, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public MaterialRequeridoResponseDto update(UUID id, MaterialRequeridoRequestDto request) {
        MaterialRequerido entidad = entidades.bloquear(MaterialRequerido.class, id);
        var anterior = toResponse(entidad);
        if (!Objects.equals(anterior.operacionId(), request.operacionId())
                || !Objects.equals(anterior.articuloId(), request.articuloId())) {
            protegerMaterialDeReproceso(anterior, request.articuloId());
        }
        applyRequest(request, entidad);
        repository.flush();
        entidades.refrescar(entidad);
        var respuesta = toResponse(entidad);
        auditoria.auditarCambioDeCatalogo("materiales_requeridos", id, "ACTUALIZAR", anterior, respuesta);
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public void delete(UUID id) {
        MaterialRequerido entidad = entidades.bloquear(MaterialRequerido.class, id);
        var anterior = toResponse(entidad);
        protegerMaterialDeReproceso(anterior, null);
        repository.delete(entidad);
        repository.flush();
        auditoria.auditarCambioDeCatalogo("materiales_requeridos", id, "ELIMINAR", anterior, null);
    }

    private void protegerMaterialDeReproceso(MaterialRequeridoResponseDto material, UUID articuloDestino) {
        UUID articulo = material.articuloId();
        UUID operacion = material.operacionId();
        if (articulo == null || operacion == null) return;

        // Comparte el bloqueo por artículo con las autorizaciones, consumos y devoluciones.
        Stream.of(articulo, articuloDestino).filter(Objects::nonNull).distinct().sorted()
                .forEach(id -> entidades.bloquear(Articulo.class, id));
        if (!repository.existsByOperacion_IdAndArticulo_IdAndIdNot(operacion, articulo, material.id())
                && disposiciones.existeReprocesoQueRequiereMaterial(operacion, articulo)) {
            throw new ConflictException("El material debe permanecer en la receta mientras un reproceso autorizado pueda utilizarlo.");
        }
    }

    private void applyRequest(MaterialRequeridoRequestDto request, MaterialRequerido entity) {
        entity.setOperacion(entidades.referencia(OperacionProducto.class, request.operacionId()));
        entity.setArticulo(entidades.referencia(Articulo.class, request.articuloId()));
        entity.setCantidadPorUnidad(request.cantidadPorUnidad());
    }

    private MaterialRequeridoResponseDto toResponse(MaterialRequerido entity) {
        return new MaterialRequeridoResponseDto(
            entity.getId(),
            entidades.id(entity.getOperacion()),
            entidades.id(entity.getArticulo()),
            entity.getCantidadPorUnidad()
        );
    }
}
