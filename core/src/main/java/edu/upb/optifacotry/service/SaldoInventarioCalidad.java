package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.UsoInventario;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Component
class SaldoInventarioCalidad {

    private final JdbcTemplate jdbc;

    SaldoInventarioCalidad(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    BigDecimal utilizable(UUID articulo, UUID almacen, UUID lote, boolean sinAsignar, UUID excluirReserva,
                          UsoInventario uso, UUID bloqueoExento, BigDecimal cantidadExenta) {
        var saldos = cargar(articulo, almacen, lote, sinAsignar, excluirReserva,
                uso == null ? "CALIDAD" : uso.name(), bloqueoExento, cantidadExenta);
        if (saldos.isEmpty()) {
            return BigDecimal.ZERO;
        }
        var saldo = saldos.getFirst();
        var global = exigirSaldo(saldo.existentesGlobal, saldo.reservadasGlobal, saldo.bloqueadasGlobal, saldo.cruceGlobal);
        return sinAsignar ? global.disponibles()
                : exigirSaldo(saldo.existentes, saldo.reservadas, saldo.bloqueadas, saldo.cruce)
                    .disponibles().min(global.disponibles());
    }

    BigDecimal cruceConRecepcion(UUID articulo, UUID almacen, UUID lote, BigDecimal cantidad, boolean conReserva) {
        // Calidad puede bloquear material retenido. Solo atribuimos la parte que no cabe
        // en el resto del saldo físico y nunca la imputamos a una reserva confirmada.
        var cupo = jdbc.query("""
                SELECT existentes - bloqueadas - bloqueo_global
                FROM saldo_inventario_sin_restriccion_recepcion(?, ?, ?, 'CALIDAD', NULL, NULL, 0)
                WHERE lote_id = ?
                """, rs -> rs.next() ? rs.getBigDecimal(1) : null, articulo, almacen, lote, lote);
        if (cupo == null || cantidad.compareTo(cupo) > 0) {
            throw new ConflictException("La cantidad supera el saldo físico del lote que aún puede bloquearse.");
        }
        var saldo = cargar(articulo, almacen, lote, false, null, "CALIDAD", null, BigDecimal.ZERO).getFirst();
        var libre = exigirSaldo(saldo.existentes, BigDecimal.ZERO, saldo.bloqueadas, BigDecimal.ZERO).disponibles();
        var cruce = cantidad.subtract(libre).max(BigDecimal.ZERO);
        if (conReserva && cruce.signum() > 0) {
            throw new ConflictException("La cantidad reservada no puede incluir material retenido por recepción.");
        }
        return cruce;
    }

    static void validarCantidad(BigDecimal cantidad) {
        if (cantidad == null || cantidad.signum() <= 0 || cantidad.scale() > 16_383
                || (long) cantidad.precision() - cantidad.scale() > 131_072) {
            throw new InvalidRequestException("La cantidad debe ser positiva y caber en un decimal de inventario.");
        }
    }

    private List<Partida> cargar(UUID articulo, UUID almacen, UUID lote, boolean sinAsignar,
                                          UUID excluirReserva, String uso, UUID bloqueoExento, BigDecimal cantidadExenta) {
        return jdbc.query("""
                SELECT existentes, reservadas, bloqueadas + bloqueo_global AS bloqueadas, cruce,
                       existentes_global, reservadas_global, bloqueadas_global, cruce_global
                FROM saldo_inventario_calidad(?, ?, ?, ?, ?, ?, ?)
                WHERE ? OR lote_id IS NOT DISTINCT FROM cast(? AS uuid)
                LIMIT 1
                """, (r, fila) -> new Partida(r.getBigDecimal("existentes"), r.getBigDecimal("reservadas"),
                    r.getBigDecimal("bloqueadas"), r.getBigDecimal("cruce"), r.getBigDecimal("existentes_global"),
                    r.getBigDecimal("reservadas_global"), r.getBigDecimal("bloqueadas_global"),
                    r.getBigDecimal("cruce_global")),
                articulo, almacen, lote, uso, excluirReserva, bloqueoExento, cantidadExenta, sinAsignar, lote);
    }

    static DisponibilidadInventario.Saldo calcular(BigDecimal existentes, BigDecimal reservadas,
                                                  BigDecimal bloqueadas, BigDecimal cruce) {
        if (existentes == null || existentes.signum() < 0 || reservadas == null || bloqueadas == null || cruce == null
                || cruce.compareTo(reservadas.min(bloqueadas)) > 0) {
            return null;
        }
        return DisponibilidadInventario.calcular(existentes, reservadas, bloqueadas, cruce);
    }

    private static DisponibilidadInventario.Saldo exigirSaldo(BigDecimal existentes, BigDecimal reservadas,
                                                             BigDecimal bloqueadas, BigDecimal cruce) {
        var saldo = calcular(existentes, reservadas, bloqueadas, cruce);
        if (saldo == null) {
            throw new ConflictException("El saldo utilizable no se puede verificar.");
        }
        return saldo;
    }

    private record Partida(BigDecimal existentes, BigDecimal reservadas, BigDecimal bloqueadas, BigDecimal cruce,
                           BigDecimal existentesGlobal, BigDecimal reservadasGlobal, BigDecimal bloqueadasGlobal,
                           BigDecimal cruceGlobal) {
    }
}
