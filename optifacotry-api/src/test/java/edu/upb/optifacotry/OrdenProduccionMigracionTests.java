package edu.upb.optifacotry;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class OrdenProduccionMigracionTests {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Test
    void cargaDatosDeDemoConElInicializadorDeSpringYSePuedeRepetir() {
        String esquema = "demo_monitoreo";
        migrar(esquema, "14");
        var jdbc = jdbc(esquema);
        var inicializador = new ResourceDatabasePopulator(new ClassPathResource("demo/monitoreo.sql"));
        inicializador.execute(jdbc.getDataSource());
        inicializador.execute(jdbc.getDataSource());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ordenes_produccion WHERE codigo LIKE 'OP-DEMO-%'", Long.class))
                .isEqualTo(3L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ordenes_produccion WHERE codigo LIKE 'OP-DEMO-%' AND area_id IS NOT NULL", Long.class))
                .isEqualTo(3L);
    }

    @Test
    void conservaOrdenesV7YSigueLaSecuenciaDeCodigosCanonicos() {
        String esquema = "ordenes_v7_con_datos";
        migrar(esquema, "7");
        var jdbc = jdbc(esquema);
        UUID area = UUID.randomUUID();
        UUID otraArea = UUID.randomUUID();
        UUID linea = UUID.randomUUID();
        UUID orden = UUID.randomUUID();
        jdbc.update("INSERT INTO areas (id) VALUES (?), (?)", area, otraArea);
        jdbc.update("INSERT INTO lineas (id, area_id) VALUES (?, ?)", linea, area);
        jdbc.update("INSERT INTO ordenes_produccion (id, codigo, linea_id) VALUES (?, ?, ?)",
                orden, "OP-000042", linea);
        for (String codigo : new String[]{"OP-1234", "OP-12345678texto", "OP-0123456", "OP-9999999999999999999"}) {
            jdbc.update("INSERT INTO ordenes_produccion (id, codigo, linea_id) VALUES (?, ?, ?)",
                    UUID.randomUUID(), codigo, linea);
        }

        migrar(esquema, "10");

        assertThat(jdbc.queryForObject("SELECT area_id FROM ordenes_produccion WHERE id = ?", UUID.class, orden))
                .isEqualTo(area);
        assertThat(jdbc.queryForObject("SELECT codigo FROM ordenes_produccion WHERE id = ?", String.class, orden))
                .isEqualTo("OP-000042");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ordenes_produccion WHERE area_id = ?", Long.class, area))
                .isEqualTo(5L);
        assertThat(jdbc.queryForObject("SELECT nextval('ordenes_produccion_codigo_seq')", Long.class)).isEqualTo(43L);
        assertThatThrownBy(() -> jdbc.update("UPDATE lineas SET area_id = ? WHERE id = ?", otraArea, linea))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("fk_ordenes_produccion_linea_area");
    }

    @Test
    void arrancaEnUnoYAdmiteBorradoresSinLineaEnUnaBaseNueva() {
        String esquema = "ordenes_base_nueva";
        migrar(esquema, "10");
        var jdbc = jdbc(esquema);
        UUID area = UUID.randomUUID();
        UUID orden = UUID.randomUUID();
        jdbc.update("INSERT INTO areas (id) VALUES (?)", area);

        assertThat(jdbc.queryForObject("SELECT nextval('ordenes_produccion_codigo_seq')", Long.class)).isEqualTo(1L);
        jdbc.update("INSERT INTO ordenes_produccion (id, area_id) VALUES (?, ?)", orden, area);
        assertThat(jdbc.queryForObject("SELECT linea_id FROM ordenes_produccion WHERE id = ?", UUID.class, orden))
                .isNull();
        assertThatThrownBy(() -> jdbc.update("INSERT INTO ordenes_produccion (id) VALUES (?)", UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("area_id");
    }

    @Test
    void cancelaLaMigracionSiUnaOrdenV7NoTieneAreaInferible() {
        String esquema = "ordenes_v7_sin_area";
        migrar(esquema, "7");
        var jdbc = jdbc(esquema);
        UUID linea = UUID.randomUUID();
        jdbc.update("INSERT INTO lineas (id) VALUES (?)", linea);
        jdbc.update("INSERT INTO ordenes_produccion (id, codigo, linea_id) VALUES (?, ?, ?)",
                UUID.randomUUID(), "SIN-AREA", linea);

        assertThatThrownBy(() -> migrar(esquema, "10"))
                .isInstanceOf(FlywayException.class)
                .hasRootCauseInstanceOf(SQLException.class)
                .hasStackTraceContaining("No se puede inferir el área de todas las órdenes de producción existentes.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ordenes_produccion", Long.class)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_schema = ? AND table_name = 'ordenes_produccion' AND column_name = 'area_id'
                """, Long.class, esquema)).isZero();
    }

    private void migrar(String esquema, String version) {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(esquema).defaultSchema(esquema)
                .locations("classpath:db/migration")
                .target(version).load().migrate();
    }

    private JdbcTemplate jdbc(String esquema) {
        var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        dataSource.setSchema(esquema);
        return new JdbcTemplate(dataSource);
    }
}
