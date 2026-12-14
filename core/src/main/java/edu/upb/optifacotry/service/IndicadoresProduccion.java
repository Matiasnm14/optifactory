package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.ConteoProduccion;
import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.Cobertura;
import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.Motivo;
import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.Produccion;
import edu.upb.optifacotry.repository.repos.IndicadoresProduccionRepository;
import edu.upb.optifacotry.repository.repos.IndicadoresProduccionRepository.Orden;
import edu.upb.optifacotry.service.IndicadoresOperacionService.Periodo;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import static edu.upb.optifacotry.service.IndicadoresOperacionService.metrica;

@Component
class IndicadoresProduccion {
    private static final List<String> FUENTES_PLAN = List.of("eventos_orden", "ordenes_produccion", "versiones_producto",
            "productos", "reportes_avance_orden", "registros_produccion");
    private static final List<String> FUENTES_REAL = List.of("eventos_orden", "reportes_avance_orden", "correcciones_produccion");
    private static final List<String> FUENTES_CUMPLIMIENTO = List.of("produccion.planificada", "produccion.real");

    private final IndicadoresProduccionRepository repository;

    IndicadoresProduccion(IndicadoresProduccionRepository repository) {
        this.repository = repository;
    }

    List<Produccion> calcular(UUID linea, UUID area, Periodo periodo) {
        if (!periodo.observado()) return sinOrdenes(Motivo.PERIODO_SIN_OBSERVACION);
        var ordenes = repository.consultar(linea, area, periodo.corte());
        var unidadesFijadas = ordenes.stream().filter(o -> o.lineaReporte() != null || o.avanceOperacion())
                .map(Orden::productoId).filter(Objects::nonNull).collect(Collectors.toSet());
        var grupos = new TreeMap<Grupo, Acumulado>(Comparator
                .comparing(Grupo::producto, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Grupo::unidad, Comparator.nullsLast(Comparator.naturalOrder())));
        for (Orden orden : ordenes) {
            if (fueraDePoblacion(orden, linea, periodo)) continue;
            String unidad = unidadVerificable(orden, unidadesFijadas, periodo);
            var grupo = new Grupo(orden.productoId(), unidad);
            grupos.computeIfAbsent(grupo, Acumulado::new).agregar(orden, linea, periodo);
        }
        if (grupos.isEmpty()) return sinOrdenes(Motivo.SIN_ORDENES);
        boolean ordenesSinProducto = grupos.keySet().stream().anyMatch(g -> g.producto() == null);
        return grupos.values().stream().map(a -> a.resultado(ordenesSinProducto)).toList();
    }

    private static boolean fueraDePoblacion(Orden orden, UUID linea, Periodo periodo) {
        if ((orden.canceladaEn() != null && orden.canceladaEn().isBefore(periodo.corte()))
                || (periodo.actual() && "CANCELADA".equals(orden.estado()))) return true;
        if (orden.programacionSinFecha()) return false;
        if (orden.tieneProgramacion()) {
            Instant fin = instante(orden.finHistorico());
            return (orden.lineaHistorica() != null && !linea.equals(orden.lineaHistorica()))
                    || (fin != null && !periodo.contieneFin(fin));
        }
        return orden.confirmacionFutura() || (orden.finActual() != null && !periodo.contieneFin(orden.finActual()));
    }

    private static String unidadVerificable(Orden orden, Set<UUID> unidadesFijadas, Periodo periodo) {
        if (orden.productoId() == null || orden.unidad() == null || orden.unidad().isBlank()
                || (!periodo.actual() && !unidadesFijadas.contains(orden.productoId()))) return null;
        return orden.unidad().strip();
    }

    private static boolean programacionVerificable(Orden orden, UUID linea, Periodo periodo) {
        Instant inicio = instante(orden.inicioHistorico());
        Instant fin = instante(orden.finHistorico());
        return !orden.programacionSinFecha() && orden.tieneProgramacion() && linea.equals(orden.lineaHistorica())
                && uuidValido(orden.turnoHistorico()) && inicio != null && periodo.contieneFin(fin)
                && inicio.isBefore(fin);
    }

    private static boolean uuidValido(String texto) {
        if (texto == null) return false;
        try {
            return UUID.fromString(texto).toString().equalsIgnoreCase(texto);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static Instant instante(String texto) {
        if (texto == null) return null;
        try {
            return Instant.parse(texto);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static List<Produccion> sinOrdenes(Motivo motivo) {
        var grupo = new Acumulado(new Grupo(null, null));
        grupo.motivosPlan.add(motivo);
        grupo.motivosReal.add(motivo);
        return List.of(grupo.resultado(false));
    }

    private record Grupo(UUID producto, String unidad) {
    }

    private static class Acumulado {
        private final Grupo grupo;
        private final EnumSet<Motivo> motivosPlan = EnumSet.noneOf(Motivo.class);
        private final EnumSet<Motivo> motivosReal = EnumSet.noneOf(Motivo.class);
        private BigDecimal plan;
        private BigDecimal real;
        private long ordenes;
        private long programacionNoVerificable;
        private long planVerificado;
        private long reporteFinal;
        private long reporteParcial;
        private long reporteAusente;
        private long lineaDistinta;

        Acumulado(Grupo grupo) {
            this.grupo = grupo;
        }

        void agregar(Orden orden, UUID linea, Periodo periodo) {
            ordenes++;
            contarReporte(orden, linea);
            boolean programacionVerificable = programacionVerificable(orden, linea, periodo);
            if (!programacionVerificable) {
                programacionNoVerificable++;
                marcarAmbas(Motivo.PROGRAMACION_HISTORICA_NO_VERIFICADA);
            }
            boolean cancelacionIncierta = !periodo.actual() && "CANCELADA".equals(orden.estado())
                    && orden.canceladaEn() == null;
            if (cancelacionIncierta) marcarAmbas(Motivo.CANCELACION_HISTORICA_NO_VERIFICADA);
            if (grupo.unidad() == null) marcarAmbas(Motivo.PRODUCTO_O_UNIDAD_NO_VERIFICADOS);
            if (!programacionVerificable || cancelacionIncierta || grupo.unidad() == null) {
                if (!periodo.actual() && !orden.inicioConfirmado() && orden.lineaReporte() == null) {
                    motivosPlan.add(Motivo.OBJETIVO_HISTORICO_NO_VERIFICADO);
                }
                return;
            }
            if (orden.objetivo() == null) {
                motivosPlan.add(Motivo.OBJETIVO_INVALIDO);
            } else if (!periodo.actual() && !orden.inicioConfirmado() && orden.lineaReporte() == null) {
                motivosPlan.add(Motivo.OBJETIVO_HISTORICO_NO_VERIFICADO);
            } else {
                plan = plan == null ? orden.objetivo() : plan.add(orden.objetivo());
                planVerificado++;
            }
            if (Boolean.TRUE.equals(orden.resultadoFinal())) {
                if (orden.aceptadas() == null || orden.aceptadas().signum() < 0) {
                    motivosReal.add(Motivo.ACEPTADAS_NO_VERIFICADAS);
                } else {
                    real = real == null ? orden.aceptadas() : real.add(orden.aceptadas());
                }
            }
        }

        private void contarReporte(Orden orden, UUID linea) {
            if (orden.resultadoFinal() == null) {
                reporteAusente++;
                motivosReal.add(Motivo.REPORTE_AUSENTE);
                return;
            }
            if (!linea.equals(orden.lineaReporte())) lineaDistinta++;
            if (orden.resultadoFinal()) {
                reporteFinal++;
            } else {
                reporteParcial++;
                motivosReal.add(Motivo.REPORTE_PARCIAL);
            }
        }

        private void marcarAmbas(Motivo motivo) {
            motivosPlan.add(motivo);
            motivosReal.add(motivo);
        }

        Produccion resultado(boolean ordenesSinProducto) {
            if (ordenesSinProducto) marcarAmbas(Motivo.PRODUCTO_O_UNIDAD_NO_VERIFICADOS);
            var planificada = metrica("Objetivo de unidades aceptadas de las órdenes planificadas al corte.",
                    grupo.unidad(), FUENTES_PLAN, plan, motivosPlan);
            var producida = metrica("Unidades aceptadas del último reporte global final de esas órdenes al corte.",
                    grupo.unidad(), FUENTES_REAL, real, motivosReal);
            var motivosCociente = EnumSet.noneOf(Motivo.class);
            BigDecimal cociente = null;
            boolean poblacionCompleta = planificada.cobertura() == Cobertura.COMPLETA && producida.cobertura() == Cobertura.COMPLETA;
            if (!poblacionCompleta) {
                motivosCociente.addAll(motivosPlan);
                motivosCociente.addAll(motivosReal);
                motivosCociente.add(Motivo.POBLACION_INCOMPLETA);
            }
            if (planificada.cobertura() == Cobertura.COMPLETA && plan.signum() == 0) {
                motivosCociente.add(Motivo.PLAN_CERO);
            } else if (poblacionCompleta) {
                cociente = real.movePointRight(2).divide(plan, 2, RoundingMode.HALF_UP);
            }
            return new Produccion(grupo.producto(), grupo.unidad(), planificada, producida,
                    metrica("Porcentaje de unidades aceptadas respecto al objetivo de la misma población.",
                            "%", FUENTES_CUMPLIMIENTO, cociente, motivosCociente),
                    new ConteoProduccion(ordenes, programacionNoVerificable, planVerificado, reporteFinal,
                            reporteParcial, reporteAusente, lineaDistinta));
        }
    }
}
