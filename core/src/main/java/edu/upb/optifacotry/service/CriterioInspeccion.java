package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.EvaluacionInspeccionResponseDto.Motivo;
import edu.upb.optifacotry.repository.dto.response.EvaluacionInspeccionResponseDto.Resultado;
import edu.upb.optifacotry.repository.entity.ResultadoInspeccion;
import tools.jackson.databind.JsonNode;

final class CriterioInspeccion {

    private CriterioInspeccion() {
    }

    static Clasificacion clasificar(ResultadoInspeccion medicion) {
        Motivo motivo = comparar(medicion.getCriterioAplicado(), medicion.getValor());
        Resultado resultado = switch (motivo) {
            case null -> Resultado.CONFORME;
            case BAJO_MINIMO, SOBRE_MAXIMO -> Resultado.NO_CONFORME;
            case VALOR_NO_NUMERICO, CRITERIO_NO_EVALUABLE -> Resultado.NO_EVALUABLE;
        };
        return new Clasificacion(resultado, motivo);
    }

    private static Motivo comparar(JsonNode criterio, JsonNode medicion) {
        if (criterio == null || !criterio.isObject() || criterio.isEmpty()) {
            return Motivo.CRITERIO_NO_EVALUABLE;
        }
        JsonNode minimo = criterio.get("minimo");
        JsonNode maximo = criterio.get("maximo");
        int limites = (minimo == null ? 0 : 1) + (maximo == null ? 0 : 1);
        if (criterio.size() != limites || (minimo != null && !minimo.isNumber())
                || (maximo != null && !maximo.isNumber())) {
            return Motivo.CRITERIO_NO_EVALUABLE;
        }
        if (minimo != null && maximo != null && minimo.decimalValue().compareTo(maximo.decimalValue()) > 0) {
            return Motivo.CRITERIO_NO_EVALUABLE;
        }
        if (medicion == null || !medicion.isNumber()) {
            return Motivo.VALOR_NO_NUMERICO;
        }

        var valor = medicion.decimalValue();
        if (minimo != null && valor.compareTo(minimo.decimalValue()) < 0) {
            return Motivo.BAJO_MINIMO;
        }
        if (maximo != null && valor.compareTo(maximo.decimalValue()) > 0) {
            return Motivo.SOBRE_MAXIMO;
        }
        return null;
    }

    record Clasificacion(Resultado resultado, Motivo motivo) {
    }
}
