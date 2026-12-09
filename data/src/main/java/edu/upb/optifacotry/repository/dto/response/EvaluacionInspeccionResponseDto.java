package edu.upb.optifacotry.repository.dto.response;

import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

public record EvaluacionInspeccionResponseDto(
        UUID inspeccionId, String estado, int muestrasPrevistas, int muestrasRegistradas, boolean completa,
        boolean puedeAprobar, List<RangoMuestras> muestrasFaltantes, List<ControlFaltante> controlesFaltantes,
        List<Medicion> mediciones, List<Medicion> desviaciones, List<Bloqueo> bloqueos
) {
    public record RangoMuestras(int desde, int hasta) {
    }

    public record ControlFaltante(UUID muestraId, int numeroMuestra, UUID controlId) {
    }

    public record Medicion(UUID resultadoId, UUID muestraId, int numeroMuestra, UUID controlId, JsonNode valor,
                           String unidad, JsonNode criterioAplicado, Resultado resultado, Motivo motivo) {
    }

    public record Bloqueo(CodigoBloqueo codigo, String detalle) {
    }

    public enum CodigoBloqueo {
        SIN_CONTROLES_CONFIGURADOS, SIN_MEDICIONES_EVALUABLES
    }

    public enum Resultado {
        CONFORME, NO_CONFORME, NO_EVALUABLE
    }

    public enum Motivo {
        BAJO_MINIMO, SOBRE_MAXIMO, VALOR_NO_NUMERICO, CRITERIO_NO_EVALUABLE
    }
}
