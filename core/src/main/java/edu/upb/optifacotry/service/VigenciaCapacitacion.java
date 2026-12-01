package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.DisponibilidadPersonalResponseDto.EstadoCapacitacion;
import edu.upb.optifacotry.repository.entity.PersonaCapacitacion;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

@Component
class VigenciaCapacitacion {

    private final ZoneId zona;

    VigenciaCapacitacion(@Value("${optifactory.planta.zona-horaria:America/La_Paz}") String zona) {
        this.zona = ZoneId.of(zona);
    }

    String zonaHoraria() {
        return zona.getId();
    }

    Fechas fechas(IntervaloConsulta intervalo) {
        try {
            return new Fechas(LocalDate.ofInstant(intervalo.desde(), zona),
                    LocalDate.ofInstant(intervalo.hasta().minusNanos(1), zona));
        } catch (DateTimeException e) {
            throw new InvalidRequestException("El intervalo está fuera de las fechas admitidas para la planta.");
        }
    }

    EstadoCapacitacion estado(PersonaCapacitacion registro, Fechas fechas) {
        var catalogo = registro.getCapacitacion();
        LocalDate obtenida = registro.getObtenidaEn();
        LocalDate vence = registro.getVenceEn();
        if (catalogo == null || catalogo.getActivo() == null || obtenida == null
                || (vence != null && vence.isBefore(obtenida))) {
            return EstadoCapacitacion.SIN_DATOS;
        }
        if (!catalogo.getActivo()) {
            return EstadoCapacitacion.INACTIVA;
        }
        if (obtenida.isAfter(fechas.primera())) {
            return EstadoCapacitacion.NO_VIGENTE_AL_INICIO;
        }
        if (vence != null && vence.isBefore(fechas.primera())) {
            return EstadoCapacitacion.VENCIDA;
        }
        if (vence != null && vence.isBefore(fechas.ultima())) {
            return EstadoCapacitacion.VENCE_DURANTE_INTERVALO;
        }
        return EstadoCapacitacion.VIGENTE;
    }

    IntervaloConsulta tramoVigente(PersonaCapacitacion registro, IntervaloConsulta intervalo, Fechas fechas) {
        var estado = estado(registro, fechas);
        if (estado == EstadoCapacitacion.SIN_DATOS || estado == EstadoCapacitacion.INACTIVA
                || estado == EstadoCapacitacion.VENCIDA || registro.getObtenidaEn().isAfter(fechas.ultima())) {
            return null;
        }

        LocalDate vence = registro.getVenceEn();
        Instant inicio = registro.getObtenidaEn().isAfter(fechas.primera())
                ? registro.getObtenidaEn().atStartOfDay(zona).toInstant() : intervalo.desde();
        Instant fin = vence != null && vence.isBefore(fechas.ultima())
                ? vence.plusDays(1).atStartOfDay(zona).toInstant() : intervalo.hasta();
        return fin.isAfter(inicio) ? new IntervaloConsulta(inicio, fin) : null;
    }

    record Fechas(LocalDate primera, LocalDate ultima) {
    }
}
