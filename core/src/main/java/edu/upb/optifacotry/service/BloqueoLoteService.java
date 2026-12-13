package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.BloqueoLoteRequestDto;
import edu.upb.optifacotry.repository.dto.response.BloqueoLoteResponseDto;
import edu.upb.optifacotry.repository.dto.response.BloqueoLoteResponseDto.Estado;
import edu.upb.optifacotry.repository.entity.BloqueoLote;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.ReservaMaterial;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AlmacenRepository;
import edu.upb.optifacotry.repository.repos.BloqueoLoteRepository;
import edu.upb.optifacotry.repository.repos.ReservaMaterialRepository;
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
import java.util.stream.Collectors;

@Service
public class BloqueoLoteService {
    private final BloqueoLoteRepository repository;
    private final AlmacenRepository almacenes;
    private final ReservaMaterialRepository reservas;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final ContextoCalidadLote contexto;
    private final SaldoInventarioCalidad saldos;
    private final JdbcTemplate jdbc;

    public BloqueoLoteService(BloqueoLoteRepository repository, AlmacenRepository almacenes,
                             ReservaMaterialRepository reservas, PermisosService permisos, EntidadesJpa entidades,
                             ContextoCalidadLote contexto, SaldoInventarioCalidad saldos, JdbcTemplate jdbc) {
        this.repository = repository;
        this.almacenes = almacenes;
        this.reservas = reservas;
        this.permisos = permisos;
        this.entidades = entidades;
        this.contexto = contexto;
        this.saldos = saldos;
        this.jdbc = jdbc;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<BloqueoLoteResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                BloqueoLoteRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO', 'CALIDAD')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BloqueoLoteResponseDto findById(UUID id) {
        return toResponse(contexto.bloqueoVisible(id, permisos.actorActual().areas()));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public BloqueoLoteResponseDto create(BloqueoLoteRequestDto request) {
        var actor = permisos.actorActual();
        var lote = contexto.loteVisible(request.loteId(), actor.areas());
        var articulo = contexto.bloquearArticulo(lote);
        // Las ediciones del origen del lote deben terminar antes de decidir su ámbito.
        entidades.bloquear(Lote.class, lote.getId());
        entidades.refrescar(lote);
        UUID area = contexto.area(lote);
        if (area == null || !actor.areas().contains(area)) {
            throw new ResourceNotFoundException(lote.getId());
        }
        if (!articulo.getId().equals(entidades.id(lote.getArticulo()))) {
            throw new ConflictException("El artículo del lote cambió. Vuelva a intentar la operación.");
        }
        SaldoInventarioCalidad.validarCantidad(request.cantidad());
        String usos = request.usosRestringidos().stream().map(Enum::name).sorted().collect(Collectors.joining(","));
        String motivo = request.motivo().strip();
        var anterior = repository.findByClaveOperacion(request.claveOperacion());
        if (anterior.isPresent()) {
            var bloqueo = anterior.get();
            if (!request.loteId().equals(entidades.id(bloqueo.getLote()))
                    || !request.almacenId().equals(entidades.id(bloqueo.getAlmacen()))
                    || !actor.usuarioId().equals(entidades.id(bloqueo.getResponsable()))
                    || !Objects.equals(request.reservaId(), entidades.id(bloqueo.getReserva()))
                    || !usos.equals(bloqueo.getUsosRestringidos()) || !motivo.equals(bloqueo.getMotivo())
                    || request.cantidad().compareTo(bloqueo.getCantidad()) != 0) {
                throw new ConflictException("La clave de operación ya está en uso.");
            }
            return toResponse(bloqueo);
        }

        var almacen = almacenes.findById(request.almacenId())
                .orElseThrow(() -> new ResourceNotFoundException(request.almacenId()));
        if (articulo.getUnidad() == null || articulo.getUnidad().isBlank()) {
            throw new ConflictException("El artículo requiere una unidad de inventario.");
        }
        if (request.cantidad().compareTo(saldos.cupoBloqueo(articulo.getId(), almacen.getId(), lote.getId())) > 0) {
            throw new ConflictException("La cantidad supera el saldo físico del lote que aún puede bloquearse.");
        }
        var reserva = comprobarCruce(request, articulo.getId(), actor);
        var bloqueo = new BloqueoLote();
        bloqueo.setLote(lote);
        bloqueo.setAlmacen(almacen);
        bloqueo.setReserva(reserva);
        bloqueo.setCantidad(request.cantidad());
        bloqueo.setUsosRestringidos(usos);
        bloqueo.setMotivo(motivo);
        bloqueo.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        bloqueo.setBloqueadoEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        bloqueo.setClaveOperacion(request.claveOperacion());
        return toResponse(repository.saveAndFlush(bloqueo));
    }

    private ReservaMaterial comprobarCruce(BloqueoLoteRequestDto request, UUID articuloId, PermisosService.Actor actor) {
        if (request.reservaId() == null) {
            return null;
        }
        var reserva = reservas.findOne(ReservaMaterialRepository.visibles(actor.areas())
                .and((r, c, b) -> b.equal(r.get("id"), request.reservaId())))
                .orElseThrow(() -> new ResourceNotFoundException(request.reservaId()));
        if (!ContextoCalidadLote.reservaVigente(reserva) || reserva.getCantidad() == null
                || !articuloId.equals(entidades.id(reserva.getArticulo()))
                || !request.almacenId().equals(entidades.id(reserva.getAlmacen()))
                || !request.loteId().equals(entidades.id(reserva.getLote()))) {
            throw new InvalidRequestException("El cruce requiere una reserva vigente del mismo artículo, almacén y lote.");
        }
        var confirmada = jdbc.queryForObject(
                "SELECT coalesce(sum(vigente), 0) FROM saldos_bloqueo_lote WHERE reserva_id = ?",
                BigDecimal.class, reserva.getId());
        if (confirmada.add(request.cantidad()).compareTo(reserva.getCantidad()) > 0) {
            throw new ConflictException("La cantidad supera el saldo sin cruce confirmado de la reserva.");
        }
        return reserva;
    }

    @PreAuthorize("denyAll()")
    public BloqueoLoteResponseDto update(UUID id, BloqueoLoteRequestDto request) {
        throw new ForbiddenOperationException("Los bloqueos de calidad son inmutables.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("Los bloqueos de calidad son inmutables.");
    }

    private BloqueoLoteResponseDto toResponse(BloqueoLote b) {
        return jdbc.queryForObject("""
                SELECT pendiente, reproceso, pendiente_ejecucion, pendiente_conciliacion, vigente,
                       cantidad_restringida_calidad(usos, 'RESERVA', vigente, cantidad_asignada) AS reserva,
                       cantidad_restringida_calidad(usos, 'CONSUMO_PRODUCCION', vigente, cantidad_asignada) AS produccion,
                       cantidad_restringida_calidad(usos, 'CONSUMO_MANTENIMIENTO', vigente, cantidad_asignada) AS mantenimiento,
                       cantidad_restringida_calidad(usos, 'SALIDA_GENERAL', vigente, cantidad_asignada) AS salida
                FROM saldos_bloqueo_lote WHERE id = ?
                """, (rs, fila) -> {
            var pendiente = rs.getBigDecimal("pendiente");
            var vigente = rs.getBigDecimal("vigente");
            var articulo = b.getLote().getArticulo();
            Estado estado = vigente == null ? Estado.NO_VERIFICADO : vigente.signum() == 0 ? Estado.CERRADO
                    : pendiente.compareTo(b.getCantidad()) == 0 ? Estado.PENDIENTE : Estado.PARCIAL;
            return new BloqueoLoteResponseDto(b.getId(), entidades.id(b.getLote()), entidades.id(b.getAlmacen()),
                    b.getCantidad(), b.getUsosRestringidos(), b.getMotivo(), entidades.id(b.getResponsable()),
                    b.getBloqueadoEn(), entidades.id(articulo), articulo == null ? null : articulo.getUnidad(),
                    b.getClaveOperacion(), entidades.id(b.getReserva()), pendiente, rs.getBigDecimal("reproceso"),
                    rs.getBigDecimal("pendiente_ejecucion"), rs.getBigDecimal("pendiente_conciliacion"),
                    vigente, rs.getBigDecimal("reserva"),
                    rs.getBigDecimal("produccion"), rs.getBigDecimal("mantenimiento"), rs.getBigDecimal("salida"), estado);
        }, b.getId());
    }
}
