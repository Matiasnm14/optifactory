package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ConflictosProgramacionResponseDto(
        UUID lineaId,
        Instant inicioProgramado,
        Instant finProgramado,
        Estado estadoOrdenes,
        long ordenesSinPeriodoVerificado,
        List<ConflictoOrden> conflictos,
        Pagina pagina,
        Estado estadoMantenimiento,
        List<ConflictoMantenimiento> conflictosMantenimiento,
        List<AlternativaMantenimiento> alternativasMantenimiento
) {
    public enum Estado {
        CONFLICTOS, SIN_CONFLICTOS, NO_VERIFICADO
    }

    public record ConflictoOrden(UUID ordenId, String codigo, String estado, Instant inicioSolapamiento,
                                 Instant finSolapamiento) {
    }

    public record ConflictoMantenimiento(UUID revisionId, UUID maquinaId, String maquinaCodigo, String maquinaNombre,
                                         Instant inicioSolapamiento, Instant finSolapamiento) {
    }

    public record AlternativaMantenimiento(UUID operacionId, String operacionNombre, UUID maquinaId,
                                           String maquinaCodigo, String maquinaNombre) {
    }

    public record Pagina(int numero, int tamano, long totalElementos, int totalPaginas) {
    }
}
