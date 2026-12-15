package edu.upb.optifacotry.service;

import edu.upb.optifacotry.service.exception.InvalidRequestException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

@Component
class HorarioPlanta {

    private final ZoneId zona;

    HorarioPlanta(@Value("${optifactory.planta.zona-horaria:America/La_Paz}") String zona) {
        this.zona = ZoneId.of(zona);
    }

    String zonaHoraria() {
        return zona.getId();
    }

    LocalDate ultimoDiaIncluido(Instant fin) {
        return fin.minusNanos(1).atZone(zona).toLocalDate();
    }

    LocalDate vigenciaParaReserva(Instant fin) {
        var hoy = LocalDate.now(zona);
        var ultimo = fin == null ? hoy : ultimoDiaIncluido(fin);
        return ultimo.isAfter(hoy) ? ultimo : hoy;
    }

    Instant resolver(LocalDateTime hora) {
        var offsets = zona.getRules().getValidOffsets(hora);
        if (offsets.size() != 1) {
            throw new InvalidRequestException("Elegí una hora que exista una sola vez en la zona de la planta.");
        }
        return hora.toInstant(offsets.getFirst());
    }

    boolean contieneInicio(LocalTime empieza, LocalTime termina, Instant programado) {
        if (programado == null) {
            return false;
        }
        try {
            LocalTime inicio = programado.atZone(zona).toLocalTime();
            return empieza.isBefore(termina)
                    ? !inicio.isBefore(empieza) && inicio.isBefore(termina)
                    : !inicio.isBefore(empieza) || inicio.isBefore(termina);
        } catch (DateTimeException e) {
            return false;
        }
    }
}
