package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.MovimientoInventarioRequestDto;
import edu.upb.optifacotry.repository.dto.response.MovimientoInventarioResponseDto;
import edu.upb.optifacotry.repository.entity.Almacen;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.MovimientoInventario;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.TipoMovimientoInventario;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.MovimientoInventarioRepository;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class MovimientoInventarioService {

    private final MovimientoInventarioRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public MovimientoInventarioService(MovimientoInventarioRepository repository,
                                       PermisosService permisos,
                                       EntidadesJpa entidades) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<MovimientoInventarioResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                MovimientoInventarioRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public MovimientoInventarioResponseDto findById(UUID id) {
        var filtro = MovimientoInventarioRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public MovimientoInventarioResponseDto create(MovimientoInventarioRequestDto request) {
        var actor = permisos.actorActual();
        var tipo = tipoDe(request.tipo());
        if (request.articuloId() == null || request.almacenId() == null || request.claveOperacion() == null) {
            throw new InvalidRequestException("El movimiento requiere artículo, almacén y clave de operación.");
        }
        var movimiento = new MovimientoInventario();
        movimiento.setTipo(tipo.name());
        movimiento.setArticulo(entidades.referencia(Articulo.class, request.articuloId()));
        movimiento.setAlmacen(entidades.referencia(Almacen.class, request.almacenId()));
        movimiento.setLote(entidades.referencia(Lote.class, request.loteId()));
        movimiento.setCantidad(request.cantidad());
        aplicarContexto(request, tipo, movimiento, actor.areas());
        verificarAmbito(movimiento, actor.areas());
        movimiento.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        movimiento.setRegistradoEn(Instant.now());
        movimiento.setClaveOperacion(request.claveOperacion());
        var guardado = repository.saveAndFlush(movimiento);
        entidades.refrescar(guardado);
        return toResponse(guardado);
    }

    private TipoMovimientoInventario tipoDe(String tipo) {
        try {
            return TipoMovimientoInventario.valueOf(tipo == null ? "" : tipo);
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("El tipo debe ser ENTRADA, SALIDA o DEVOLUCION.");
        }
    }

    private void aplicarContexto(MovimientoInventarioRequestDto request, TipoMovimientoInventario tipo,
                                 MovimientoInventario movimiento, Set<UUID> areas) {
        boolean destino = request.operacionOrdenId() != null || request.intervencionId() != null;
        if (request.detalleRecepcionId() != null) {
            throw new InvalidRequestException("Los detalles de recepción se aplican desde el flujo de recepciones.");
        }
        if (tipo == TipoMovimientoInventario.DEVOLUCION) {
            if (destino || request.movimientoOrigenId() == null) {
                throw new InvalidRequestException("La devolución requiere una salida de origen y hereda su destino.");
            }
            var origen = repository.findById(request.movimientoOrigenId())
                    .orElseThrow(() -> new ResourceNotFoundException(request.movimientoOrigenId()));
            verificarAmbito(origen, areas);
            if (!TipoMovimientoInventario.SALIDA.name().equals(origen.getTipo())
                    || !request.articuloId().equals(entidades.id(origen.getArticulo()))
                    || !request.almacenId().equals(entidades.id(origen.getAlmacen()))
                    || !Objects.equals(request.loteId(), entidades.id(origen.getLote()))) {
                throw new InvalidRequestException("La devolución debe coincidir con el artículo, almacén y lote de la salida.");
            }
            movimiento.setMovimientoOrigen(origen);
            movimiento.setOperacionOrden(origen.getOperacionOrden());
            movimiento.setIntervencion(origen.getIntervencion());
        } else {
            if (request.movimientoOrigenId() != null || (tipo == TipoMovimientoInventario.ENTRADA && destino)
                    || (request.operacionOrdenId() != null && request.intervencionId() != null)) {
                throw new InvalidRequestException("Las referencias no corresponden al tipo de movimiento.");
            }
            movimiento.setOperacionOrden(entidades.referencia(OperacionOrden.class, request.operacionOrdenId()));
            movimiento.setIntervencion(entidades.referencia(Intervencion.class, request.intervencionId()));
        }
    }

    private void verificarAmbito(MovimientoInventario movimiento, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var lote = movimiento.getLote();
            var origen = lote == null ? null : lote.getOperacionOrigen();
            var operacion = movimiento.getOperacionOrden();
            var intervencion = movimiento.getIntervencion();
            var maquina = intervencion == null ? null : intervencion.getMaquina();
            var linea = maquina == null ? null : maquina.getLinea();
            if (origen == null && operacion == null && intervencion == null) return List.copyOf(areas);
            return AmbitoAreas.presentes(area(origen == null ? null : origen.getOrden()),
                    area(operacion == null ? null : operacion.getOrden()),
                    entidades.id(linea == null ? null : linea.getArea()));
        });
    }

    private UUID area(OrdenProduccion orden) {
        return orden == null ? null : entidades.id(orden.getArea());
    }

    @PreAuthorize("denyAll()")
    public MovimientoInventarioResponseDto update(UUID id, MovimientoInventarioRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    private MovimientoInventarioResponseDto toResponse(MovimientoInventario entity) {
        return new MovimientoInventarioResponseDto(
            entity.getId(),
            entity.getTipo(),
            entidades.id(entity.getArticulo()),
            entidades.id(entity.getLote()),
            entidades.id(entity.getAlmacen()),
            entity.getCantidad(),
            entidades.id(entity.getOperacionOrden()),
            entidades.id(entity.getIntervencion()),
            entidades.id(entity.getDetalleRecepcion()),
            entidades.id(entity.getMovimientoOrigen()),
            entidades.id(entity.getResponsable()),
            entity.getRegistradoEn(),
            entity.getClaveOperacion()
        );
    }
}
