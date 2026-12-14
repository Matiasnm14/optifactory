package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.ConteoParadas;
import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.Metrica;
import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.Motivo;
import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.Paradas;
import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.PorCausa;
import edu.upb.optifacotry.repository.entity.CausaParada;
import edu.upb.optifacotry.repository.entity.HistorialCausaParada;
import edu.upb.optifacotry.repository.entity.Parada;
import edu.upb.optifacotry.repository.repos.HistorialCausaParadaRepository;
import edu.upb.optifacotry.repository.repos.ParadaRepository;
import edu.upb.optifacotry.service.IndicadoresOperacionService.Periodo;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import static edu.upb.optifacotry.service.IndicadoresOperacionService.metrica;

@Component
class IndicadoresParadas {
    private static final List<String> FUENTES_TOTAL = List.of("paradas");
    private static final List<String> FUENTES_CAUSA = List.of("paradas", "historial_causas_parada");

    private final ParadaRepository paradas;
    private final HistorialCausaParadaRepository historial;
    private final EntidadesJpa entidades;

    IndicadoresParadas(ParadaRepository paradas, HistorialCausaParadaRepository historial, EntidadesJpa entidades) {
        this.paradas = paradas;
        this.historial = historial;
        this.entidades = entidades;
    }

    Paradas calcular(UUID lineaId, UUID areaId, Periodo periodo) {
        if (!periodo.observado()) return sinParadas(Motivo.PERIODO_SIN_OBSERVACION);
        var registros = paradas.paraIndicadores(lineaId, areaId, periodo.desde(), periodo.corte()).stream()
                .filter(p -> afectaPeriodo(p, periodo)).toList();
        if (registros.isEmpty()) return sinParadas(Motivo.SIN_PARADAS);
        var cambios = historial.findByParada_IdInOrderByCambiadoEnAscIdAsc(registros.stream().map(Parada::getId).toList())
                .stream().collect(Collectors.groupingBy(h -> entidades.id(h.getParada())));
        var total = new Acumulado();
        var porCausa = new TreeMap<Causa, Acumulado>(
                Comparator.comparing(Causa::id, Comparator.nullsLast(Comparator.naturalOrder())));
        for (Parada parada : registros) {
            CausaParada causa = causaAlCorte(parada, cambios.getOrDefault(parada.getId(), List.of()), periodo.corte());
            var clave = causa == null ? new Causa(null, "SIN_CLASIFICAR") : new Causa(entidades.id(causa), causa.getNombre());
            var observacion = observar(parada, lineaId, periodo);
            total.agregar(observacion, causa == null);
            porCausa.computeIfAbsent(clave, k -> new Acumulado()).agregar(observacion, causa == null);
        }
        var resultado = porCausa.entrySet().stream().map(e -> {
            var causa = e.getKey();
            var acumulado = e.getValue();
            if (causa.id() == null) acumulado.motivos.add(Motivo.CAUSA_SIN_CLASIFICAR);
            return new PorCausa(causa.id(), causa.nombre(), acumulado.duracion(true), acumulado.conteos());
        }).toList();
        return new Paradas(total.duracion(false), resultado, total.conteos());
    }

    private static boolean afectaPeriodo(Parada parada, Periodo periodo) {
        Instant inicio = parada.getInicio();
        Instant fin = parada.getFin();
        if (inicio == null) return fin == null || !fin.isBefore(periodo.desde());
        if (fin == null) return inicio.isBefore(periodo.corte());
        if (fin.isBefore(inicio)) return fin.isBefore(periodo.corte()) && !inicio.isBefore(periodo.desde());
        if (inicio.equals(fin)) return !inicio.isBefore(periodo.desde()) && inicio.isBefore(periodo.corte());
        return inicio.isBefore(periodo.corte()) && fin.isAfter(periodo.desde());
    }

    private Observacion observar(Parada parada, UUID lineaId, Periodo periodo) {
        var lineaMaquina = parada.getMaquina() == null ? null : entidades.id(parada.getMaquina().getLinea());
        var lineaOrden = parada.getOrden() == null ? null : entidades.id(parada.getOrden().getLinea());
        boolean atribuida = lineaId.equals(entidades.id(parada.getLinea()))
                && (lineaMaquina == null || lineaMaquina.equals(lineaId))
                && (lineaOrden == null || lineaOrden.equals(lineaId));
        Instant inicio = parada.getInicio();
        Instant fin = parada.getFin();
        boolean abierta = fin == null;
        boolean intervaloValido = inicio != null && (abierta || !fin.isBefore(inicio));
        if (!atribuida || !intervaloValido) return new Observacion(null, atribuida, intervaloValido, abierta);
        Instant recortadoDesde = inicio.isBefore(periodo.desde()) ? periodo.desde() : inicio;
        Instant recortadoHasta = abierta || fin.isAfter(periodo.corte()) ? periodo.corte() : fin;
        Duration tramo = Duration.between(recortadoDesde, recortadoHasta);
        var segundos = BigDecimal.valueOf(tramo.getSeconds()).add(BigDecimal.valueOf(tramo.getNano(), 9));
        return new Observacion(segundos, true, true, abierta);
    }

    private static CausaParada causaAlCorte(Parada parada, List<HistorialCausaParada> cambios, Instant corte) {
        if (cambios.isEmpty()) return parada.getCausa();
        if (cambios.stream().anyMatch(c -> c.getCambiadoEn() == null)) return null;
        HistorialCausaParada ultimo = null;
        for (HistorialCausaParada cambio : cambios) {
            if (!cambio.getCambiadoEn().isBefore(corte)) break;
            ultimo = cambio;
        }
        return ultimo == null ? cambios.getFirst().getCausaAnterior() : ultimo.getCausaNueva();
    }

    private static Paradas sinParadas(Motivo motivo) {
        var total = new Acumulado();
        total.motivos.add(motivo);
        return new Paradas(total.duracion(false), List.of(), total.conteos());
    }

    private record Causa(UUID id, String nombre) {
    }

    private record Observacion(BigDecimal segundos, boolean atribuida, boolean intervaloValido, boolean abierta) {
    }

    private static class Acumulado {
        private final EnumSet<Motivo> motivos = EnumSet.noneOf(Motivo.class);
        private BigDecimal segundos;
        private long registros;
        private long observadas;
        private long abiertas;
        private long atribucionNoVerificable;
        private long intervalosInvalidos;
        private long sinClasificar;

        void agregar(Observacion observacion, boolean causaDesconocida) {
            registros++;
            if (causaDesconocida) sinClasificar++;
            if (!observacion.atribuida()) {
                atribucionNoVerificable++;
                motivos.add(Motivo.ATRIBUCION_LINEA_NO_VERIFICADA);
            }
            if (!observacion.intervaloValido()) {
                intervalosInvalidos++;
                motivos.add(Motivo.INTERVALO_PARADA_INVALIDO);
            }
            if (observacion.segundos() != null) {
                observadas++;
                segundos = segundos == null ? observacion.segundos() : segundos.add(observacion.segundos());
                if (observacion.abierta()) {
                    abiertas++;
                    motivos.add(Motivo.PARADA_ABIERTA);
                }
            }
        }

        Metrica duracion(boolean porCausa) {
            String definicion = porCausa ? "Duración acumulada de las paradas registradas para la causa al corte."
                    : "Duración acumulada de los registros de parada que se solapan con el período observado.";
            return metrica(definicion, "segundos", porCausa ? FUENTES_CAUSA : FUENTES_TOTAL, segundos, motivos);
        }

        ConteoParadas conteos() {
            return new ConteoParadas(registros, observadas, abiertas, atribucionNoVerificable, intervalosInvalidos, sinClasificar);
        }
    }
}
