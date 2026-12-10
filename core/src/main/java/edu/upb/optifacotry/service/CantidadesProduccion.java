package edu.upb.optifacotry.service;

import edu.upb.optifacotry.service.exception.InvalidRequestException;

import java.math.BigDecimal;

final class CantidadesProduccion {
    private static final int MAX_DIGITOS_ENTEROS_NUMERIC = 131_072;
    private static final int MAX_DIGITOS_DECIMALES_NUMERIC = 16_383;

    private CantidadesProduccion() {
    }

    static void validar(BigDecimal total, String campoTotal, BigDecimal aceptadas,
                        BigDecimal rechazadas, BigDecimal pendientes) {
        validarCantidad(total, campoTotal);
        validarCantidad(aceptadas, "aceptadas");
        validarCantidad(rechazadas, "rechazadas");
        validarCantidad(pendientes, "pendientes");
        if (total.compareTo(aceptadas.add(rechazadas).add(pendientes)) != 0) {
            throw new InvalidRequestException("El total procesado debe ser igual a la suma de aceptadas, rechazadas y pendientes.");
        }
    }

    private static void validarCantidad(BigDecimal cantidad, String campo) {
        if (cantidad == null) {
            throw new InvalidRequestException("La cantidad '" + campo + "' es obligatoria.");
        }
        if (cantidad.signum() < 0) {
            throw new InvalidRequestException("La cantidad '" + campo + "' no puede ser negativa.");
        }
        if (cantidad.scale() > MAX_DIGITOS_DECIMALES_NUMERIC
                || (long) cantidad.precision() - cantidad.scale() > MAX_DIGITOS_ENTEROS_NUMERIC) {
            throw new InvalidRequestException("La cantidad '" + campo + "' excede el rango decimal admitido.");
        }
    }
}
