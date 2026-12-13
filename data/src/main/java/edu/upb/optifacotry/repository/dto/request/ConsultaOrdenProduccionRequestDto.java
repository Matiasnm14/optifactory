package edu.upb.optifacotry.repository.dto.request;

import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.UUID;

public record ConsultaOrdenProduccionRequestDto(
    String identificador,
    String estado,
    UUID productoId,
    UUID lineaId,
    String prioridad,
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaObjetivoDesde,
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fechaObjetivoHasta
) {
    public ConsultaOrdenProduccionRequestDto {
        identificador = textoOpcional(identificador);
        estado = textoOpcional(estado);
        prioridad = textoOpcional(prioridad);
    }

    private static String textoOpcional(String valor) {
        return valor == null || valor.isBlank() ? null : valor.strip();
    }
}
