package edu.upb.optifacotry.repository.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record IndicadoresOperacionResponseDto(
        UUID lineaId, Instant desde, Instant hasta, Instant corte, String zonaHoraria,
        List<Produccion> produccion, Paradas paradas
) {
    public enum Cobertura { COMPLETA, PARCIAL, SIN_DATOS }

    public enum Motivo {
        PERIODO_SIN_OBSERVACION, SIN_ORDENES, PROGRAMACION_HISTORICA_NO_VERIFICADA,
        CANCELACION_HISTORICA_NO_VERIFICADA, OBJETIVO_HISTORICO_NO_VERIFICADO, OBJETIVO_INVALIDO,
        PRODUCTO_O_UNIDAD_NO_VERIFICADOS, REPORTE_AUSENTE, REPORTE_PARCIAL, ACEPTADAS_NO_VERIFICADAS,
        POBLACION_INCOMPLETA, PLAN_CERO, SIN_PARADAS, ATRIBUCION_LINEA_NO_VERIFICADA,
        INTERVALO_PARADA_INVALIDO, PARADA_ABIERTA, CAUSA_SIN_CLASIFICAR
    }

    public record Metrica(String definicion, String unidad, List<String> fuentes, BigDecimal valor,
                          Cobertura cobertura, List<Motivo> motivos) {
    }

    public record Produccion(UUID productoId, String unidad, Metrica planificada, Metrica real,
                             Metrica cumplimiento, ConteoProduccion conteos) {
    }

    public record ConteoProduccion(long ordenes, long programacionNoVerificable, long planVerificado,
                                   long reporteFinal, long reporteParcial, long reporteAusente,
                                   long reportesConLineaDistinta) {
    }

    public record Paradas(Metrica total, List<PorCausa> porCausa, ConteoParadas conteos) {
    }

    public record PorCausa(UUID causaId, String causa, Metrica duracion, ConteoParadas conteos) {
    }

    public record ConteoParadas(long registros, long observadas, long abiertas, long atribucionNoVerificable,
                               long intervalosInvalidos, long sinClasificar) {
    }
}
