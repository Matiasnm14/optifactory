package edu.upb.optifacotry.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

@Component
class BloqueoSeguridadArea {
    private final JdbcTemplate jdbc;

    BloqueoSeguridadArea(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void bloquear(UUID areaId) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                (rs, row) -> Boolean.TRUE, "retorno-suspension:" + areaId);
    }
}
