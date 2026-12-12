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
class PlanPreventivoMigrationTests {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Test
    void v27ConservaLaMaquinaYResuelveClavesDuplicadas() {
        String esquema = "preventivo_v27";
        migrar(esquema, "24");
        var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword());
        dataSource.setSchema(esquema);
        var jdbc = new JdbcTemplate(dataSource);

        UUID area = UUID.randomUUID();
        UUID linea = UUID.randomUUID();
        UUID maquina = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        UUID primera = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID duplicada = UUID.fromString("00000000-0000-0000-0000-000000000002");
        String clave = "FECHA:2026-01-01T00:00:00Z";

        jdbc.update("INSERT INTO areas (id, nombre, activo) VALUES (?, ?, true)", area, "Área preventivo");
        jdbc.update("INSERT INTO lineas (id, nombre, area_id, activo) VALUES (?, ?, ?, true)",
                linea, "Línea preventivo", area);
        jdbc.update("INSERT INTO maquinas (id, codigo, nombre, linea_id, activo) VALUES (?, ?, ?, ?, true)",
                maquina, "PREV-MIG", "Equipo preventivo", linea);
        jdbc.update("""
                INSERT INTO planes_preventivos
                    (id, maquina_id, tipo_vencimiento, frecuencia_tiempo, fecha_base, actividades, activo)
                VALUES (?, ?, 'FECHA', interval '7 days', now(), 'Revisión semanal', true)
                """, plan, maquina);
        jdbc.update("""
                INSERT INTO revisiones_preventivas (id, plan_id, clave_vencimiento, estado)
                VALUES (?, ?, ?, 'PENDIENTE')
                """, primera, plan, clave);
        jdbc.update("""
                INSERT INTO revisiones_preventivas (id, plan_id, clave_vencimiento, estado)
                VALUES (?, ?, ?, 'COMPLETADA')
                """, duplicada, plan, clave);

        migrar(esquema, "27");

        assertThat(jdbc.queryForObject("SELECT maquina_id FROM revisiones_preventivas WHERE id = ?",
                UUID.class, primera)).isEqualTo(maquina);
        assertThat(jdbc.queryForObject("SELECT maquina_id FROM revisiones_preventivas WHERE id = ?",
                UUID.class, duplicada)).isEqualTo(maquina);
        assertThat(jdbc.queryForObject("SELECT clave_vencimiento FROM revisiones_preventivas WHERE id = ?",
                String.class, primera)).isEqualTo(clave);
        assertThat(jdbc.queryForObject("SELECT clave_vencimiento FROM revisiones_preventivas WHERE id = ?",
                String.class, duplicada)).startsWith(clave + ":DUPLICADO:");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO revisiones_preventivas (id, plan_id, maquina_id, clave_vencimiento, estado)
                VALUES (?, ?, ?, ?, 'PENDIENTE')
                """, UUID.randomUUID(), plan, maquina, clave))
                .isInstanceOf(DataIntegrityViolationException.class);

        UUID otraMaquina = UUID.randomUUID();
        jdbc.update("INSERT INTO maquinas (id, codigo, nombre, linea_id, activo) VALUES (?, ?, ?, ?, true)",
                otraMaquina, "PREV-MIG-B", "Equipo preventivo B", linea);
        jdbc.update("""
                INSERT INTO revisiones_preventivas (id, plan_id, maquina_id, clave_vencimiento, estado)
                VALUES (?, ?, ?, ?, 'PENDIENTE')
                """, UUID.randomUUID(), plan, otraMaquina, clave);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM revisiones_preventivas WHERE plan_id = ? AND clave_vencimiento = ?
                """, Integer.class, plan, clave)).isEqualTo(2);
    }

    private void migrar(String esquema, String version) {
        Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(esquema).defaultSchema(esquema).locations("classpath:db/migration")
                .target(version).load().migrate();
    }
}
