package edu.upb.optifacotry;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class EstimacionReparacionMigrationTests {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Test
    void v20ConservaLegadoYProtegeNuevosRegistros() {
        String esquema = "estimaciones_v20";
        migrar(esquema, "19");
        var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        dataSource.setSchema(esquema);
        var jdbc = new JdbcTemplate(dataSource);
        UUID antigua = UUID.randomUUID();
        jdbc.update("INSERT INTO estimaciones_reparacion (id, motivo) VALUES (?, ?)", antigua, "Legado incompleto");
        migrar(esquema, "20");
        assertThat(jdbc.queryForObject("SELECT revision FROM estimaciones_reparacion WHERE id = ?", Long.class, antigua)).isPositive();
        assertThat(jdbc.queryForObject("SELECT motivo FROM estimaciones_reparacion WHERE id = ?", String.class, antigua))
                .isEqualTo("Legado incompleto");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO estimaciones_reparacion (id) VALUES (?)", UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("""
                SELECT convalidated FROM pg_constraint
                WHERE conname = 'chk_estimaciones_reparacion_datos' AND connamespace = ?::regnamespace
                """, Boolean.class, esquema)).isFalse();
    }

    private void migrar(String esquema, String version) {
        Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(esquema).defaultSchema(esquema).locations("classpath:db/migration")
                .target(version).load().migrate();
    }
}
