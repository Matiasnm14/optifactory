package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ReservaMaterialRequestDto;
import edu.upb.optifacotry.repository.dto.response.ReservaMaterialResponseDto;
import edu.upb.optifacotry.repository.entity.Almacen;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.ReservaMaterial;
import edu.upb.optifacotry.repository.repos.ReservaMaterialRepository;
import edu.upb.optifacotry.repository.repos.BloqueoLoteRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class ReservaMaterialService {
    private static final Set<String> CERRADAS = Set.of("LIBERADA", "CANCELADA", "CONSUMIDA");

    private final ReservaMaterialRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final MaterialesOrdenService materiales;
    private final MovimientoInventarioService inventario;
    private final BloqueoLoteRepository bloqueos;
    private final ContextoCalidadLote contextoCalidad;

    public ReservaMaterialService(ReservaMaterialRepository repository,
                                  PermisosService permisos,
                                  EntidadesJpa entidades, MovimientoInventarioService inventario, MaterialesOrdenService materiales,
                                  BloqueoLoteRepository bloqueos, ContextoCalidadLote contextoCalidad) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.inventario = inventario;
        this.materiales = materiales;
        this.bloqueos = bloqueos;
        this.contextoCalidad = contextoCalidad;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<ReservaMaterialResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                ReservaMaterialRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public ReservaMaterialResponseDto findById(UUID id) {
        var filtro = ReservaMaterialRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'SUPERVISION_PRODUCCION')")
    @Transactional
    public ReservaMaterialResponseDto create(ReservaMaterialRequestDto request) {
        var actor = permisos.actorActual();
        SaldoInventarioCalidad.validarCantidad(request.cantidad());
        if (request.ordenId() == null || request.articuloId() == null || request.almacenId() == null
                || (request.estado() != null && !"ACTIVA".equalsIgnoreCase(request.estado().strip()))) {
            throw new InvalidRequestException("Se requiere orden, artículo y almacén para una reserva activa.");
        }
        var orden = entidades.bloquear(OrdenProduccion.class, request.ordenId());
        if (orden.getArea() == null || !actor.areas().contains(entidades.id(orden.getArea()))) {
            throw new ResourceNotFoundException(request.ordenId());
        }
        if (orden.getEstado() == null || Set.of("FINALIZADA", "CERRADA", "COMPLETADA", "CANCELADA")
                .contains(orden.getEstado().strip().toUpperCase(Locale.ROOT))) {
            throw new ConflictException("La orden no admite nuevas reservas.");
        }

        // Serializar también órdenes distintas que compiten por el mismo saldo.
        var articulo = entidades.bloquear(Articulo.class, request.articuloId());
        var lote = request.loteId() == null ? null : contextoCalidad.loteVisible(request.loteId(), actor.areas());
        if (lote != null && (!Boolean.TRUE.equals(articulo.getRequiereLote())
                || !request.articuloId().equals(entidades.id(lote.getArticulo())))) {
            throw new InvalidRequestException("El lote no corresponde al artículo de la reserva.");
        }
        if (request.cantidad().compareTo(inventario.saldoUtilizable(request.articuloId(), request.almacenId(),
                request.loteId(), lote == null, null)) > 0) {
            throw new ConflictException("La reserva supera la cantidad utilizable verificable.");
        }
        var demanda = materiales.demandas(orden.getId()).stream()
                .filter(d -> request.articuloId().equals(d.articulo())).findFirst()
                .orElseThrow(() -> new ConflictException("La orden no requiere ese material."));
        if (demanda.pendiente() == null || request.cantidad().compareTo(demanda.pendiente()) > 0) {
            throw new ConflictException("La cantidad supera la necesidad pendiente verificable de la orden.");
        }
        var visible = materiales.calcular(demanda, actor.areas()).opciones().stream()
                .filter(o -> o.almacenId().equals(request.almacenId()) && (lote == null || o.loteId().equals(request.loteId())))
                .map(MaterialesOrdenService.Opcion::disponible).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        if (request.cantidad().compareTo(visible) > 0) {
            throw new ConflictException("La reserva supera el saldo disponible en las ubicaciones autorizadas.");
        }
        var entidad = new ReservaMaterial();
        entidad.setOrden(orden);
        entidad.setArticulo(articulo);
        entidad.setAlmacen(entidades.referencia(Almacen.class, request.almacenId()));
        entidad.setLote(lote);
        entidad.setCantidad(request.cantidad());
        entidad.setEstado("ACTIVA");
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public ReservaMaterialResponseDto update(UUID id, ReservaMaterialRequestDto request) {
        var actor = permisos.actorActual();
        ReservaMaterial entidad = entidades.bloquear(ReservaMaterial.class, id);
        verificarAreas(entidad, actor.areas());
        if (!Objects.equals(entidades.id(entidad.getArticulo()), request.articuloId())) {
            throw new InvalidRequestException("La reserva conserva su artículo de origen.");
        }
        if (request.articuloId() != null) entidades.bloquear(Articulo.class, request.articuloId());
        protegerCruceConfirmado(entidad, request);
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        verificarSaldo(entidad);
        repository.flush();
        entidades.refrescar(entidad);
        return toResponse(entidad);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public void delete(UUID id) {
        var actor = permisos.actorActual();
        ReservaMaterial entidad = entidades.bloquear(ReservaMaterial.class, id);
        verificarAreas(entidad, actor.areas());
        if (entidad.getArticulo() != null) entidades.bloquear(Articulo.class, entidades.id(entidad.getArticulo()));
        repository.delete(entidad);
        repository.flush();
    }

    private void verificarAreas(ReservaMaterial entidad, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var orden = entidad.getOrden();
            var lote = entidad.getLote();
            return AmbitoAreas.presentes(orden == null ? null : entidades.id(orden.getArea()),
                    lote == null ? null : contextoCalidad.area(lote));
        });
    }

    private void protegerCruceConfirmado(ReservaMaterial reserva, ReservaMaterialRequestDto request) {
        if (bloqueos.existsByReserva_Id(reserva.getId())
                && (!Objects.equals(entidades.id(reserva.getAlmacen()), request.almacenId())
                    || !Objects.equals(entidades.id(reserva.getLote()), request.loteId())
                    || !Objects.equals(entidades.id(reserva.getOrden()), request.ordenId())
                    || request.cantidad() == null || reserva.getCantidad() == null
                    || reserva.getCantidad().compareTo(request.cantidad()) != 0
                    || (!ContextoCalidadLote.reservaVigente(reserva) && request.estado() != null
                        && "ACTIVA".equalsIgnoreCase(request.estado().strip())))) {
            throw new ConflictException("Una reserva con cruce confirmado conserva sus referencias y cantidad y solo puede cerrarse.");
        }
    }

    private void applyRequest(ReservaMaterialRequestDto request, ReservaMaterial entity) {
        entity.setOrden(entidades.referencia(OrdenProduccion.class, request.ordenId()));
        entity.setArticulo(entidades.referencia(Articulo.class, request.articuloId()));
        entity.setAlmacen(entidades.referencia(Almacen.class, request.almacenId()));
        entity.setLote(entidades.referencia(Lote.class, request.loteId()));
        entity.setCantidad(request.cantidad());
        String estado = request.estado() == null ? "" : request.estado().strip().toUpperCase(Locale.ROOT);
        if (!"ACTIVA".equals(estado) && !CERRADAS.contains(estado)) {
            throw new InvalidRequestException("Estado de reserva inválido.");
        }
        entity.setEstado(estado);
    }

    private void verificarSaldo(ReservaMaterial reserva) {
        UUID articuloId = entidades.id(reserva.getArticulo());
        UUID almacenId = entidades.id(reserva.getAlmacen());
        if (articuloId == null || almacenId == null || reserva.getCantidad() == null
                || reserva.getCantidad().signum() <= 0) {
            throw new InvalidRequestException("La reserva requiere artículo, almacén y cantidad positiva.");
        }
        var articulo = entidades.bloquear(Articulo.class, articuloId);
        var lote = reserva.getLote();
        if (lote != null && (!Boolean.TRUE.equals(articulo.getRequiereLote())
                || !articuloId.equals(entidades.id(lote.getArticulo())))) {
            throw new InvalidRequestException("El lote no corresponde al artículo de la reserva.");
        }
        if (!CERRADAS.contains(reserva.getEstado()) && reserva.getCantidad().compareTo(inventario.saldoUtilizable(
                articuloId, almacenId, entidades.id(lote), lote == null, reserva.getId())) > 0) {
            throw new ConflictException("La reserva supera la cantidad utilizable verificable.");
        }
    }

    private ReservaMaterialResponseDto toResponse(ReservaMaterial entity) {
        return new ReservaMaterialResponseDto(
            entity.getId(),
            entidades.id(entity.getOrden()),
            entidades.id(entity.getArticulo()),
            entidades.id(entity.getAlmacen()),
            entidades.id(entity.getLote()),
            entity.getCantidad(),
            entity.getEstado()
        );
    }
}
