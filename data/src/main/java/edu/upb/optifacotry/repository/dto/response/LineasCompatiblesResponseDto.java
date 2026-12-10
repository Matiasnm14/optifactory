package edu.upb.optifacotry.repository.dto.response;

import java.util.List;
import java.util.UUID;

public record LineasCompatiblesResponseDto(
        UUID versionId,
        EstadoCompatibilidad estado,
        List<OpcionLinea> lineas,
        Pagina pagina
) {
    public enum EstadoCompatibilidad {
        SIN_VERSION, SIN_OPERACIONES, SIN_COBERTURA_COMPLETA, DISPONIBLE
    }

    public record OpcionLinea(UUID id, String nombre, String ubicacion) {
    }

    public record Pagina(int numero, int tamano, long totalElementos, int totalPaginas) {
    }
}
