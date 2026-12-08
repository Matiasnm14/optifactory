package edu.upb.optifacotry.repository.dto.response;

import java.util.List;
import java.util.UUID;

public record FichaMaquinaResponseDto(
        MaquinaResponseDto maquina,
        String nombreLinea,
        UUID areaId,
        EstadoOperativoResponseDto ultimoEstadoRegistrado,
        List<DocumentoMaquinaResponseDto> documentos,
        boolean capacidadesAutorizadas,
        List<RecursoCompatibleResponseDto> capacidades
) {}
