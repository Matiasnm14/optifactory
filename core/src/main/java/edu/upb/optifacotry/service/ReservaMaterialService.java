package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ReservaMaterialRequestDto;
import edu.upb.optifacotry.repository.dto.response.ReservaMaterialResponseDto;
import edu.upb.optifacotry.repository.entity.Almacen;
import edu.upb.optifacotry.repository.entity.EventoReserva;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.ReservaMaterial;
import edu.upb.optifacotry.repository.repos.ReservaMaterialRepository;
import edu.upb.optifacotry.repository.repos.EventoReservaRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class ReservaMaterialService {

    private final ReservaMaterialRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final MaterialesOrdenService materiales;
    private final MovimientoInventarioService inventario;
    private final EventoReservaRepository eventos;
    private final ContextoCalidadLote contextoCalidad;

    public ReservaMaterialService(ReservaMaterialRepository repository,
                                  PermisosService permisos,
                                  EntidadesJpa entidades, MovimientoInventarioService inventario, MaterialesOrdenService materiales,
                                  EventoReservaRepository eventos, ContextoCalidadLote contextoCalidad) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.inventario = inventario;
        this.materiales = materiales;
        this.eventos = eventos;
        this.contextoCalidad = contextoCalidad;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<ReservaMaterialResponseDto> findAll(UUID ordenId, Pageable pageable) {
        var filtro = ReservaMaterialRepository.visibles(permisos.actorActual().areas());
        if (ordenId != null) {
            filtro = filtro.and((r, q, b) -> b.equal(r.get("orden").get("id"), ordenId));
        }
        return repository.findAll(filtro, pageable).map(this::toResponse);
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
        SaldoInventarioCalidad.validarCantidad(request.cantidad());
        if (request.ordenId() == null || request.articuloId() == null || request.almacenId() == null
                || (request.estado() != null && !"ACTIVA".equalsIgnoreCase(request.estado().strip()))) {
            throw new InvalidRequestException("Se requiere orden, artículo y almacén para una reserva activa.");
        }
        var orden = entidades.bloquear(OrdenProduccion.class, request.ordenId());
        var actor = autorizarEscritura();
        if (orden.getArea() == null || !actor.areas().contains(entidades.id(orden.getArea()))) {
            throw new ResourceNotFoundException(request.ordenId());
        }
        if (orden.getEstado() == null || Set.of("FINALIZADA", "CERRADA", "COMPLETADA", "CANCELADA")
                .contains(orden.getEstado().strip().toUpperCase(Locale.ROOT))) {
            throw new ConflictException("La orden no admite nuevas reservas.");
        }

        // Serializar también órdenes distintas que compiten por el mismo saldo.
        var articulo = entidades.bloquear(Articulo.class, request.articuloId());
        var lote = entidades.referencia(Lote.class, request.loteId());
        if (lote != null) {
            AmbitoAreas.verificar(actor.areas(), () -> AmbitoAreas.presentes(
                    entidades.id(orden.getArea()), contextoCalidad.area(lote)));
        }
        if (lote != null && (!Boolean.TRUE.equals(articulo.getRequiereLote())
                || !request.articuloId().equals(entidades.id(lote.getArticulo())))) {
            throw new InvalidRequestException("El lote no corresponde al artículo de la reserva.");
        }
        if (request.cantidad().compareTo(inventario.saldoUtilizable(request.articuloId(), request.almacenId(),
                request.loteId(), lote == null, null)) > 0) {
            throw new ConflictException("La reserva supera la cantidad utilizable verificable.");
        }
        var demanda = materiales.demandas(orden.getId(), orden.getFinProgramado()).stream()
                .filter(d -> request.articuloId().equals(d.articulo())).findFirst()
                .orElseThrow(() -> new ConflictException("La orden no requiere ese material."));
        if (demanda.pendiente() == null || request.cantidad().compareTo(demanda.pendiente()) > 0) {
            throw new ConflictException("La cantidad supera la necesidad pendiente verificable de la orden.");
        }
        if (demanda.reservada().add(request.cantidad()).compareTo(demanda.requerida()) > 0) {
            throw new ConflictException("Debe liberar la reserva del lote que vence antes de la fecha requerida para poder reemplazarla.");
        }
        var visible = materiales.saldos(demanda, actor.areas()).disponible(request.almacenId(), request.loteId());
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
        registrarEvento(guardada, "RESERVA", null);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'SUPERVISION_PRODUCCION')")
    @Transactional
    public ReservaMaterialResponseDto update(UUID id, ReservaMaterialRequestDto request) {
        var reserva = bloquearVisible(id);
        if (!"LIBERADA".equalsIgnoreCase(request.estado())
                || !Objects.equals(entidades.id(reserva.getArticulo()), request.articuloId())
                || !Objects.equals(entidades.id(reserva.getAlmacen()), request.almacenId())
                || !Objects.equals(entidades.id(reserva.getLote()), request.loteId())
                || !Objects.equals(entidades.id(reserva.getOrden()), request.ordenId())
                || request.cantidad() == null || reserva.getCantidad() == null
                || reserva.getCantidad().compareTo(request.cantidad()) != 0) {
            throw new ConflictException("Solo se permite liberar la reserva conservando sus referencias y cantidad.");
        }
        return liberar(reserva, request.motivo());
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'SUPERVISION_PRODUCCION')")
    @Transactional
    public ReservaMaterialResponseDto liberar(UUID id, String motivo) {
        return liberar(bloquearVisible(id), motivo);
    }

    private PermisosService.Actor autorizarEscritura() {
        var actor = permisos.actorActualParaEscritura();
        if (!actor.roles().contains("INVENTARIO") && !actor.roles().contains("SUPERVISION_PRODUCCION")) {
            throw new ForbiddenOperationException("La cuenta no tiene permiso para gestionar reservas.");
        }
        return actor;
    }

    private ReservaMaterial bloquearVisible(UUID id) {
        Specification<ReservaMaterial> porId = (r, q, b) -> b.equal(r.get("id"), id);
        if (!repository.exists(porId.and(ReservaMaterialRepository.visibles(permisos.actorActual().areas())))) {
            throw new ResourceNotFoundException(id);
        }
        // Comparte el bloqueo de orden con el alta y con la captura de reservas al cancelar.
        repository.ordenDeReserva(id).ifPresent(ordenId -> entidades.bloquear(OrdenProduccion.class, ordenId));
        var reserva = entidades.bloquear(ReservaMaterial.class, id);
        var actor = autorizarEscritura();
        var filtro = ReservaMaterialRepository.visibles(actor.areas());
        if (!repository.exists(filtro.and(porId))) {
            throw new ResourceNotFoundException(id);
        }
        return reserva;
    }

    private ReservaMaterialResponseDto liberar(ReservaMaterial reserva, String motivo) {
        String razon = TextoVisible.exigir(motivo, "motivo");
        if (!ContextoCalidadLote.reservaVigente(reserva)) {
            throw new ConflictException("La reserva ya no está vigente.");
        }
        if (reserva.getArticulo() == null || reserva.getCantidad() == null || reserva.getCantidad().signum() <= 0) {
            throw new ConflictException("Revise el material y la cantidad de la reserva histórica.");
        }
        entidades.bloquear(Articulo.class, entidades.id(reserva.getArticulo()));
        reserva.setEstado("LIBERADA");
        registrarEvento(reserva, "LIBERACION", razon);
        return toResponse(reserva);
    }

    private void registrarEvento(ReservaMaterial reserva, String accion, String motivo) {
        var evento = new EventoReserva();
        evento.setReserva(reserva);
        evento.setAccion(accion);
        evento.setCantidad(reserva.getCantidad());
        evento.setMotivo(motivo);
        evento.setResponsable(entidades.referencia(Usuario.class, permisos.actorActual().usuarioId()));
        evento.setOcurridoEn(Instant.now());
        eventos.saveAndFlush(evento);
    }

    private ReservaMaterialResponseDto toResponse(ReservaMaterial entity) {
        return new ReservaMaterialResponseDto(
            entity.getId(),
            entidades.id(entity.getOrden()),
            entidades.id(entity.getArticulo()),
            entidades.id(entity.getAlmacen()),
            entidades.id(entity.getLote()),
            entity.getCantidad(),
            entity.getCantidadNoFinita(),
            entity.getEstado(),
            entity.getAlmacen() == null ? null : entity.getAlmacen().getNombre(),
            entity.getLote() == null ? null : entity.getLote().getCodigo(),
            entity.getLote() == null ? null : entity.getLote().getVencimiento()
        );
    }
}
