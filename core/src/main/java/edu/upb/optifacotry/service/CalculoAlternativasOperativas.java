package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.CompararAlternativasRequestDto;
import edu.upb.optifacotry.repository.dto.request.CompararAlternativasRequestDto.Tipo;
import edu.upb.optifacotry.repository.dto.response.ComparacionInterrupcionResponseDto.Contexto;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Estado;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
class CalculoAlternativasOperativas {
    private static final long MAX_SEGUNDOS = Duration.ofDays(90).toSeconds();

    private final DatosAlternativasOperativas datos;
    private final CoberturaPersonalProgramacion personal;
    private final RevisionPreventivaService mantenimiento;
    private final JsonMapper json;

    CalculoAlternativasOperativas(DatosAlternativasOperativas datos, CoberturaPersonalProgramacion personal,
                                 RevisionPreventivaService mantenimiento, JsonMapper json) {
        this.datos = datos;
        this.personal = personal;
        this.mantenimiento = mantenimiento;
        this.json = json;
    }

    Resultado evaluar(OrdenProduccion orden, Contexto contexto, Linea linea, CompararAlternativasRequestDto.Opcion opcion) {
        var faltantes = json.createObjectNode();
        var restricciones = json.createObjectNode();
        var recursos = json.createObjectNode();
        var versionId = orden.getVersion() == null ? null : orden.getVersion().getId();
        var requerimientos = datos.requerimientos(versionId, contexto.cantidadPendiente());
        recursos.set("materiales", json.valueToTree(requerimientos));
        recursos.put("saldoMateriales", "NO_VERIFICADO");
        faltantes.put("MATERIALES", "Saldo exacto sin verificar. Las cantidades son requerimientos registrados para el pendiente.");
        var controles = versionId == null ? List.<UUID>of() : datos.controlesObligatorios(versionId);
        recursos.set("controlesCalidadObligatorios", json.valueToTree(controles));
        faltantes.put("CALIDAD", controles.isEmpty() ? "No hay controles obligatorios verificables en el catálogo."
                : "Los controles deben ejecutarse y aprobarse durante la producción.");
        if (contexto.cantidadPendiente() == null) {
            faltantes.put("AVANCE", "Falta un acumulado oficial con cantidad aceptada y objetivo.");
        }
        if (contexto.fechaLimite() == null) {
            faltantes.put("PLAZO", "Falta fecha objetivo o fin programado para calcular el retraso.");
        }

        Instant inicio = inicio(contexto, opcion, faltantes);
        Map<UUID, List<DatosAlternativasOperativas.Recurso>> porOperacion = versionId == null ? Map.of()
                : datos.candidatos(versionId, linea.getId()).stream().collect(Collectors.groupingBy(
                        DatosAlternativasOperativas.Recurso::operacion, LinkedHashMap::new, Collectors.toList()));
        boolean compatible = Boolean.TRUE.equals(linea.getActivo()) && !porOperacion.isEmpty()
                && porOperacion.values().stream().allMatch(grupo -> grupo.stream().anyMatch(DatosAlternativasOperativas.Recurso::compatible));
        if (!Boolean.TRUE.equals(linea.getActivo())) {
            restricciones.put("LINEA_INACTIVA", "La línea seleccionada no está activa.");
        } else if (porOperacion.isEmpty()) {
            faltantes.put("COMPATIBILIDAD", "Falta una versión con operaciones registradas.");
        } else if (!compatible) {
            restricciones.put("COMPATIBILIDAD", "La línea no tiene recursos compatibles para todas las operaciones.");
        }
        recursos.set("maquinasPorOperacion", json.valueToTree(porOperacion.entrySet().stream()
                .map(entrada -> new MaquinasOperacion(entrada.getKey(), entrada.getValue().stream()
                        .map(DatosAlternativasOperativas.Recurso::maquina).filter(java.util.Objects::nonNull).distinct().toList()))
                .toList()));

        Long segundos = duracion(linea, contexto, faltantes);
        if (segundos != null) recursos.put("duracionNominalSegundos", segundos);
        Instant fin = compatible && inicio != null && segundos != null ? inicio.plusSeconds(segundos) : null;
        if (fin == null) {
            faltantes.put("VENTANA", "No se puede verificar personal, paradas, programación ni seguridad sin un intervalo estimable.");
        } else if (fin.isAfter(inicio)) {
            verificarVentana(orden, contexto, opcion, linea, inicio, fin, porOperacion, recursos, restricciones, faltantes);
        }
        Long retraso = fin == null || contexto.fechaLimite() == null ? null
                : Math.max(0, Duration.between(contexto.fechaLimite(), fin).getSeconds());
        return new Resultado(inicio, fin, retraso, recursos, restricciones, faltantes);
    }

    private Instant inicio(Contexto contexto, CompararAlternativasRequestDto.Opcion opcion, ObjectNode faltantes) {
        var inicio = opcion.disponibleDesde();
        if (inicio != null && inicio.isAfter(contexto.evaluadaEn().plus(Duration.ofDays(365)))) {
            throw new InvalidRequestException("El inicio propuesto debe estar dentro de los próximos 365 días.");
        }
        if (opcion.tipo() == Tipo.ESPERAR_REPARACION) {
            if (contexto.finParada() != null && (inicio == null || contexto.finParada().isAfter(inicio))) {
                inicio = contexto.finParada();
            } else if (contexto.finParada() == null) {
                faltantes.put("REPARACION", inicio == null ? "Todavía no se conoce cuándo se reanudará la máquina."
                        : "La reanudación en la fecha propuesta es un supuesto pendiente de confirmación.");
            }
        }
        if (inicio == null) {
            faltantes.put("INICIO", "Falta indicar cuándo podría comenzar el escenario.");
            return null;
        }
        return inicio.isBefore(contexto.evaluadaEn()) ? contexto.evaluadaEn() : inicio;
    }

    private Long duracion(Linea linea, Contexto contexto, ObjectNode faltantes) {
        var pendiente = contexto.cantidadPendiente();
        if (pendiente == null) return null;
        if (pendiente.signum() == 0) return 0L;
        var capacidad = linea.getCapacidad();
        var periodo = datos.periodoCapacidad(linea.getId());
        String unidadCapacidad = linea.getUnidadCapacidad();
        if (capacidad == null || capacidad.signum() <= 0 || periodo == null || periodo.signum() <= 0
                || unidadCapacidad == null || contexto.unidad() == null
                || !unidadCapacidad.strip().equalsIgnoreCase(contexto.unidad().strip())) {
            faltantes.put("CAPACIDAD", "Falta una capacidad de línea positiva con período fijo y unidad compatible.");
            return null;
        }
        var segundos = pendiente.multiply(periodo).divide(capacidad, 0, RoundingMode.CEILING);
        if (segundos.compareTo(BigDecimal.valueOf(MAX_SEGUNDOS)) > 0) {
            faltantes.put("CAPACIDAD", "La duración nominal supera el horizonte de evaluación de 90 días.");
            return null;
        }
        return segundos.longValueExact();
    }

    private void verificarVentana(OrdenProduccion orden, Contexto contexto, CompararAlternativasRequestDto.Opcion opcion,
                                  Linea linea, Instant inicio, Instant fin,
                                  Map<UUID, List<DatosAlternativasOperativas.Recurso>> porOperacion, ObjectNode recursos,
                                  ObjectNode restricciones, ObjectNode faltantes) {
        var lineaId = linea.getId();
        var excluida = opcion.tipo() == Tipo.ESPERAR_REPARACION ? contexto.paradaId() : null;
        var bloqueadas = new java.util.HashSet<>(datos.maquinasConParada(lineaId, excluida, inicio, fin));
        mantenimiento.ventanas(inicio, fin).forEach(ventana -> bloqueadas.add(ventana.maquinaId()));
        for (var grupo : porOperacion.values()) {
            if (grupo.stream().anyMatch(r -> r.maquina() != null && !bloqueadas.contains(r.maquina()))) continue;
            if (grupo.stream().anyMatch(DatosAlternativasOperativas.Recurso::coberturaLinea)) {
                faltantes.put("MAQUINAS", "Hay operaciones cuya cobertura de línea no identifica una máquina disponible.");
            } else {
                restricciones.put("MAQUINAS", "Una operación no tiene máquina compatible libre de paradas o mantenimiento confirmado.");
            }
        }
        var programacion = datos.programacionLinea(lineaId, orden.getId(), inicio, fin);
        if (programacion.solape()) {
            restricciones.put("PROGRAMACION", "Hay otra orden con una ventana programada que se superpone.");
        }
        if (programacion.sinHorarioVerificable()) {
            faltantes.put("PROGRAMACION", "Hay otra orden activa en la línea sin un horario completo y válido.");
        }
        var cobertura = personal.evaluar(orden, linea, new IntervaloConsulta(inicio, fin));
        recursos.set("personal", json.valueToTree(cobertura));
        if (cobertura.estado() == Estado.FALTANTE) {
            restricciones.put("PERSONAL", "Hay tramos sin la dotación o la capacitación requerida.");
        } else if (cobertura.estado() == Estado.NO_VERIFICADO) {
            faltantes.put("PERSONAL", "La cobertura de personal no se puede confirmar para todos los tramos.");
        }
        if (datos.suspendida(orden.getArea().getId(), lineaId, orden.getId(), inicio, fin)) {
            restricciones.put("SEGURIDAD", "Hay una suspensión de seguridad aplicable durante el intervalo.");
        }
    }

    record Resultado(Instant inicio, Instant fin, Long retraso, ObjectNode recursos, ObjectNode restricciones,
                     ObjectNode faltantes) {
    }

    private record MaquinasOperacion(UUID operacionId, List<UUID> maquinasCompatibles) {
    }
}
