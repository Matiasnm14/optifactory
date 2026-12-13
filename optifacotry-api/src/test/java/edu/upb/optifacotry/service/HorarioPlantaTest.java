package edu.upb.optifacotry.service;

import edu.upb.optifacotry.service.exception.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HorarioPlantaTest {

    @Test
    void resuelveSegunLaZonaConfigurada() {
        var hora = LocalDateTime.parse("2026-12-19T06:00");
        assertThat(new HorarioPlanta("UTC").resolver(hora)).isEqualTo(Instant.parse("2026-12-19T06:00:00Z"));
        assertThat(new HorarioPlanta("America/La_Paz").resolver(hora))
                .isEqualTo(Instant.parse("2026-12-19T10:00:00Z"));
    }

    @Test
    void rechazaHorasInexistentesYAmbiguas() {
        var horario = new HorarioPlanta("America/New_York");
        assertThatThrownBy(() -> horario.resolver(LocalDateTime.parse("2026-03-08T02:30")))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> horario.resolver(LocalDateTime.parse("2026-11-01T01:30")))
                .isInstanceOf(InvalidRequestException.class);
    }
}
