package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record PrevisualizacionAlternativaResponseDto(
        DecisionAlternativaResponseDto decision, String alternativa, BigDecimal pendienteAprobado, BigDecimal pendienteActual,
        long revisionAvance, Programacion anterior, Programacion propuesta, Instant inicioAprobado, Instant finAprobado,
        List<Maquinas> maquinas, List<Material> materiales, Map<String, String> restricciones,
        Map<String, String> datosNoVerificables, Map<String, String> avisos, String confirmacion) {

    public record Programacion(UUID lineaId, String linea, UUID turnoId, Instant inicio, Instant fin, Instant programadoEn, String estado) {
    }

    public record Maquinas(UUID operacionId, List<UUID> disponibles) {
    }

    public record Material(UUID articuloId, String nombre, String unidad, BigDecimal requerida,
                           BigDecimal cubierta, List<UUID> reservasVerificadas) {
    }
}
