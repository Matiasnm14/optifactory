package edu.upb.optifacotry.repository.dto.request;

import jakarta.validation.constraints.NotBlank;

import java.util.UUID;

public record MaquinaRequestDto(
    @NotBlank(message = "Indica el código de la máquina.") String codigo,
    UUID lineaId,
    UUID fuenteId,
    String nombre,
    String ubicacion,
    String caracteristicas,
    String identificadorExterno,
    Boolean activo
) {
    public MaquinaRequestDto {
        if (codigo != null) {
            codigo = codigo.strip();
        }
    }
}
