package edu.upb.optifacotry.service;

import java.math.BigDecimal;

/** Calcula el saldo para un artículo, almacén y lote en una misma unidad. */
public final class DisponibilidadInventario {
    private DisponibilidadInventario() {}

    public static Saldo calcular(BigDecimal existentes, BigDecimal reservadas,
                                 BigDecimal bloqueadas, BigDecimal reservadasBloqueadas) {
        exigirNoNegativa(existentes, "existentes");
        exigirNoNegativa(reservadas, "reservadas");
        exigirNoNegativa(bloqueadas, "bloqueadas");
        exigirNoNegativa(reservadasBloqueadas, "reservadasBloqueadas");

        if (reservadasBloqueadas.compareTo(reservadas.min(bloqueadas)) > 0) {
            throw new IllegalArgumentException("El solapamiento excede las reservas o los bloqueos.");
        }

        BigDecimal restringidas = reservadas.add(bloqueadas).subtract(reservadasBloqueadas);
        BigDecimal saldo = existentes.subtract(restringidas);
        return new Saldo(existentes, reservadas, bloqueadas, reservadasBloqueadas,
                saldo.max(BigDecimal.ZERO), saldo.negate().max(BigDecimal.ZERO));
    }

    private static void exigirNoNegativa(BigDecimal cantidad, String campo) {
        if (cantidad == null || cantidad.signum() < 0) {
            throw new IllegalArgumentException(campo + " requiere una cantidad conocida y no negativa.");
        }
    }

    public record Saldo(BigDecimal existentes, BigDecimal reservadas, BigDecimal bloqueadas,
                        BigDecimal reservadasBloqueadas, BigDecimal disponibles, BigDecimal deficit) {}
}
