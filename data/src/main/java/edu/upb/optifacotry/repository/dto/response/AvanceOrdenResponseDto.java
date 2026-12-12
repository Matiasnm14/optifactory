package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

public record AvanceOrdenResponseDto(
        UUID operacionOrdenId,
        EstadoAcumulado estado,
        long revision,
        BigDecimal cantidadObjetivo,
        BigDecimal procesadas,
        BigDecimal aceptadas,
        BigDecimal rechazadas,
        BigDecimal pendientes,
        BigDecimal aceptadasFaltantes,
        UUID ultimaCorreccionId
) {
    public enum EstadoAcumulado {
        SIN_OPERACION, SIN_REPORTES, PARCIAL, CONFIRMADO
    }
}
