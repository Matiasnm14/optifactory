package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ConfirmarDisposicionLoteRequestDto;
import edu.upb.optifacotry.repository.dto.request.DisposicionLoteRequestDto;
import edu.upb.optifacotry.repository.dto.response.DisposicionLoteResponseDto;
import edu.upb.optifacotry.repository.dto.response.DisposicionLoteResponseDto.Estado;
import edu.upb.optifacotry.repository.entity.BloqueoLote;
import edu.upb.optifacotry.repository.entity.DecisionLote;
import edu.upb.optifacotry.repository.entity.DisposicionLote;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.DisposicionLoteRepository;
import edu.upb.optifacotry.repository.repos.OperacionOrdenRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Service
public class DisposicionLoteService {
    private final DisposicionLoteRepository repository;
    private final OperacionOrdenRepository operaciones;
    private final MovimientoInventarioService movimientos;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final ContextoCalidadLote contexto;
    private final JdbcTemplate jdbc;

    public DisposicionLoteService(DisposicionLoteRepository repository, OperacionOrdenRepository operaciones,
                                 MovimientoInventarioService movimientos, PermisosService permisos, EntidadesJpa entidades,
                                 ContextoCalidadLote contexto, JdbcTemplate jdbc) {
        this.repository = repository;
        this.operaciones = operaciones;
        this.movimientos = movimientos;
        this.permisos = permisos;
        this.entidades = entidades;
        this.contexto = contexto;
        this.jdbc = jdbc;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<DisposicionLoteResponseDto> findAll(UUID bloqueoId, Pageable pageable) {
        var areas = permisos.actorActual().areas();
        var filtro = DisposicionLoteRepository.visibles(areas);
        if (bloqueoId != null) {
            contexto.bloqueoVisible(bloqueoId, areas);
            filtro = filtro.and((r, c, b) -> b.equal(r.get("bloqueo").get("id"), bloqueoId));
        }
        return repository.findAll(filtro, pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DisposicionLoteResponseDto findById(UUID id) {
        return toResponse(contexto.disposicionVisible(id, permisos.actorActual().areas()));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public DisposicionLoteResponseDto create(DisposicionLoteRequestDto request) {
        var actor = permisos.actorActual();
        var bloqueo = contexto.bloqueoVisible(request.bloqueoId(), actor.areas());
        contexto.bloquearArticulo(bloqueo.getLote());
        SaldoInventarioCalidad.validarCantidad(request.cantidad());
        var anterior = repository.findByClaveOperacion(request.claveOperacion());
        if (anterior.isPresent()) {
            verificarReintento(anterior.get(), request, actor.usuarioId());
            return toResponse(anterior.get());
        }

        var disposicion = new DisposicionLote();
        disposicion.setBloqueo(bloqueo);
        disposicion.setDecision(request.decision().name());
        disposicion.setCantidad(request.cantidad());
        disposicion.setJustificacion(request.justificacion().strip());
        disposicion.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        disposicion.setDecididaEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        disposicion.setClaveOperacion(request.claveOperacion());
        verificarTransicion(disposicion, request);

        return toResponse(repository.saveAndFlush(disposicion));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public DisposicionLoteResponseDto confirmar(UUID id, ConfirmarDisposicionLoteRequestDto request) {
        var actor = permisos.actorActual();
        var disposicion = contexto.disposicionVisible(id, actor.areas());
        contexto.bloquearArticulo(disposicion.getBloqueo().getLote());
        entidades.refrescar(disposicion);
        var existente = disposicion.getMovimiento();
        if (existente != null) {
            if (!request.claveOperacion().equals(existente.getClaveOperacion())
                    || !actor.usuarioId().equals(entidades.id(existente.getResponsable()))) {
                throw new ConflictException("La disposición ya se confirmó con otra operación.");
            }
            return toResponse(disposicion);
        }
        if (disposicion.getClaveOperacion() == null || !DecisionLote.valueOf(disposicion.getDecision()).requiereSalida()) {
            throw new InvalidRequestException("Solo se pueden confirmar devoluciones a proveedor o descartes pendientes.");
        }
        ContextoCalidadLote.exigirSinReservaVigente(disposicion.getBloqueo());
        var salida = movimientos.registrarSalidaCalidad(disposicion, request.claveOperacion());
        disposicion.setMovimiento(salida);
        repository.flush();
        return toResponse(disposicion);
    }

    private void verificarTransicion(DisposicionLote disposicion, DisposicionLoteRequestDto request) {
        var bloqueo = disposicion.getBloqueo();
        if ((request.decision().requiereSalida() || request.decision() == DecisionLote.REPROCESO)
                && bloqueo.getAlmacen() == null) {
            throw new ConflictException("La ejecución requiere un bloqueo con almacén identificado.");
        }
        if (request.decision() == DecisionLote.REPROCESO) {
            if (request.operacionOrdenId() == null || request.reprocesoOrigenId() != null) {
                throw new InvalidRequestException("La autorización de reproceso requiere una operación de orden.");
            }
            var operacion = operaciones.findById(request.operacionOrdenId())
                    .orElseThrow(() -> new ResourceNotFoundException(request.operacionOrdenId()));
            if (!Objects.equals(contexto.area(bloqueo.getLote()), contexto.area(operacion))) {
                throw new ResourceNotFoundException(request.operacionOrdenId());
            }
            disposicion.setOperacionOrden(operacion);
        } else if (request.operacionOrdenId() != null) {
            throw new InvalidRequestException("La operación de orden solo se indica para autorizar el reproceso.");
        }

        BigDecimal pendiente = request.reprocesoOrigenId() == null ? pendienteDecision(bloqueo)
                : vincularReproceso(disposicion, request.reprocesoOrigenId());
        if (pendiente == null || request.cantidad().compareTo(pendiente) > 0) {
            throw new ConflictException("La cantidad supera el saldo pendiente de la decisión.");
        }
    }

    private BigDecimal pendienteDecision(BloqueoLote bloqueo) {
        return jdbc.queryForObject("SELECT pendiente FROM saldos_bloqueo_lote WHERE id = ?",
                BigDecimal.class, bloqueo.getId());
    }

    private BigDecimal vincularReproceso(DisposicionLote disposicion, UUID reprocesoId) {
        var reproceso = repository.findById(reprocesoId)
                .filter(d -> disposicion.getBloqueo().getId().equals(entidades.id(d.getBloqueo()))
                        && DecisionLote.REPROCESO.name().equals(d.getDecision()) && d.getClaveOperacion() != null)
                .orElseThrow(() -> new ResourceNotFoundException(reprocesoId));
        disposicion.setReprocesoOrigen(reproceso);
        return contexto.saldoReproceso(reprocesoId);
    }

    private void verificarReintento(DisposicionLote anterior, DisposicionLoteRequestDto request, UUID actor) {
        if (!request.bloqueoId().equals(entidades.id(anterior.getBloqueo()))
                || !actor.equals(entidades.id(anterior.getResponsable()))
                || !request.decision().name().equals(anterior.getDecision())
                || request.cantidad().compareTo(anterior.getCantidad()) != 0
                || !request.justificacion().strip().equals(anterior.getJustificacion())
                || !Objects.equals(request.reprocesoOrigenId(), entidades.id(anterior.getReprocesoOrigen()))
                || !Objects.equals(request.operacionOrdenId(), entidades.id(anterior.getOperacionOrden()))) {
            throw new ConflictException("La clave de operación ya está en uso.");
        }
    }

    @PreAuthorize("denyAll()")
    public DisposicionLoteResponseDto update(UUID id, DisposicionLoteRequestDto request) {
        throw new ForbiddenOperationException("Las disposiciones de calidad son inmutables.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("Las disposiciones de calidad son inmutables.");
    }

    private DisposicionLoteResponseDto toResponse(DisposicionLote d) {
        var movimiento = d.getMovimiento();
        Estado estado = d.getClaveOperacion() == null ? Estado.HISTORICA : switch (DecisionLote.valueOf(d.getDecision())) {
            case LIBERACION -> Estado.APLICADA;
            case REPROCESO -> Estado.AUTORIZADA;
            case DEVOLUCION, DESCARTE -> movimiento == null ? Estado.PENDIENTE_EJECUCION : Estado.EJECUTADA;
        };
        return new DisposicionLoteResponseDto(d.getId(), entidades.id(d.getBloqueo()), d.getCantidad(), d.getDecision(),
                d.getJustificacion(), entidades.id(d.getResponsable()), d.getDecididaEn(), d.getClaveOperacion(),
                entidades.id(d.getReprocesoOrigen()), entidades.id(d.getOperacionOrden()), entidades.id(movimiento),
                movimiento == null ? null : entidades.id(movimiento.getResponsable()),
                movimiento == null ? null : movimiento.getRegistradoEn(),
                estado == Estado.AUTORIZADA ? contexto.saldoReproceso(d.getId()) : null, estado);
    }
}
