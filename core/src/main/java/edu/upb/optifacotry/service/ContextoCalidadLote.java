package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.Almacen;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.BloqueoLote;
import edu.upb.optifacotry.repository.entity.DisposicionLote;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.ReservaMaterial;
import edu.upb.optifacotry.repository.repos.BloqueoLoteRepository;
import edu.upb.optifacotry.repository.repos.DisposicionLoteRepository;
import edu.upb.optifacotry.repository.repos.LoteRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
class ContextoCalidadLote {
    private static final Set<String> RESERVAS_CERRADAS = Set.of("LIBERADA", "CANCELADA", "CONSUMIDA");
    private static final Pattern CARACTER_VISIBLE = Pattern.compile(
            "[^\\p{Z}\\p{C}\\p{M}\\x{115F}\\x{1160}\\x{2800}\\x{3164}\\x{FFA0}]");

    private final EntidadesJpa entidades;
    private final LoteRepository lotes;
    private final BloqueoLoteRepository bloqueos;
    private final DisposicionLoteRepository disposiciones;
    private final JdbcTemplate jdbc;

    ContextoCalidadLote(EntidadesJpa entidades, LoteRepository lotes, BloqueoLoteRepository bloqueos,
                        DisposicionLoteRepository disposiciones, JdbcTemplate jdbc) {
        this.entidades = entidades;
        this.lotes = lotes;
        this.bloqueos = bloqueos;
        this.disposiciones = disposiciones;
        this.jdbc = jdbc;
    }

    Lote loteVisible(UUID id, Set<UUID> areas) {
        return lotes.findOne(LoteRepository.visibles(areas).and((r, c, b) -> b.equal(r.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    BloqueoLote bloqueoVisible(UUID id, Set<UUID> areas) {
        return bloqueos.findOne(BloqueoLoteRepository.visibles(areas).and((r, c, b) -> b.equal(r.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    DisposicionLote disposicionVisible(UUID id, Set<UUID> areas) {
        return disposiciones.findOne(DisposicionLoteRepository.visibles(areas).and((r, c, b) -> b.equal(r.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    Articulo bloquearArticulo(Lote lote) {
        UUID articuloId = entidades.id(lote.getArticulo());
        if (articuloId == null) {
            throw new ConflictException("El lote requiere un artículo para controlar su saldo.");
        }
        return entidades.bloquear(Articulo.class, articuloId);
    }

    static void exigirArticuloActivo(Articulo articulo) {
        if (!Boolean.TRUE.equals(articulo.getActivo())) {
            throw new ConflictException("El artículo debe estar activo.");
        }
    }

    static void exigirAlmacenActivo(Almacen almacen) {
        if (!Boolean.TRUE.equals(almacen.getActivo())) {
            throw new ConflictException("El almacén debe estar activo.");
        }
    }

    static String textoVisible(String texto, String campo) {
        String normalizado = texto == null ? "" : texto.strip();
        if (!CARACTER_VISIBLE.matcher(normalizado).find()) {
            throw new InvalidRequestException("El campo " + campo + " debe contener texto visible.");
        }
        return normalizado;
    }

    void protegerOrigenAlDarDeAltaHistorial(Lote lote) {
        // El alta comparte el bloqueo del lote y de su operación de origen con sus ediciones.
        entidades.refrescarParaLectura(lote);
        if (lote.getOperacionOrigen() != null) {
            entidades.refrescarParaLectura(lote.getOperacionOrigen());
        }
    }

    UUID area(Lote lote) {
        return lote.getOperacionOrigen() == null ? entidades.id(lote.getArea()) : area(lote.getOperacionOrigen());
    }

    UUID area(OperacionOrden operacion) {
        return operacion.getOrden() == null ? null : entidades.id(operacion.getOrden().getArea());
    }

    void exigirOrdenEnProduccion(OperacionOrden operacion) {
        var orden = operacion.getOrden();
        if (orden != null) {
            entidades.refrescarParaLectura(orden);
        }
        if (orden == null || !"EN_PRODUCCION".equals(orden.getEstado())) {
            throw new ConflictException("La orden debe estar en producción para autorizar un reproceso o registrar una salida.");
        }
    }

    static boolean reservaVigente(ReservaMaterial reserva) {
        return reserva != null && (reserva.getEstado() == null
                || !RESERVAS_CERRADAS.contains(reserva.getEstado().strip().toUpperCase(Locale.ROOT)));
    }

    static void exigirSinReservaVigente(BloqueoLote bloqueo) {
        if (reservaVigente(bloqueo.getReserva())) {
            throw new ConflictException("La ejecución requiere que la reserva vinculada haya dejado de estar vigente.");
        }
    }

    BigDecimal saldoReproceso(UUID disposicionId) {
        return jdbc.query("SELECT disponible FROM saldos_reproceso_lote WHERE id = ?",
                (rs, fila) -> rs.getBigDecimal(1), disposicionId).stream().findFirst().orElse(BigDecimal.ZERO);
    }
}
