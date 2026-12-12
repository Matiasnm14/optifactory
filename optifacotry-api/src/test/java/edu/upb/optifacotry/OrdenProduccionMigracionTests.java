package edu.upb.optifacotry;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.SQLException;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrdenProduccionMigracionTests {

    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static DriverManagerDataSource conexion;
    private final List<String> esquemas = new ArrayList<>();

    @BeforeAll
    static void conectar() {
        String localUrl = System.getenv("OPTIFACTORY_TEST_DB_URL");
        if (localUrl != null && !localUrl.isBlank()) {
            conexion = new DriverManagerDataSource(localUrl,
                    System.getenv("OPTIFACTORY_TEST_DB_USERNAME"),
                    System.getenv("OPTIFACTORY_TEST_DB_PASSWORD"));
        } else {
            postgres.start();
            conexion = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        }
    }

    @AfterAll
    static void desconectar() {
        if (postgres.isRunning()) postgres.stop();
    }

    private String esquema(String nombre) {
        String esquema = nombre + "_" + UUID.randomUUID().toString().replace("-", "");
        esquemas.add(esquema);
        return esquema;
    }

    @AfterEach
    void limpiarEsquemasTemporales() {
        var jdbc = new JdbcTemplate(conexion);
        for (String esquema : esquemas) {
            jdbc.execute("DROP SCHEMA IF EXISTS \"" + esquema + "\" CASCADE");
        }
    }

    @Test
    void cargaDatosDeDemoConElInicializadorDeSpringYSePuedeRepetir() {
        String esquema = esquema("demo_monitoreo");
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
        String esquema = esquema("ordenes_v7_con_datos");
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
        String esquema = esquema("ordenes_base_nueva");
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
        String esquema = esquema("ordenes_v7_sin_area");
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

    @Test
    void v28ConservaCorreccionesHistoricasAlMigrarDesdeV27() {
        String esquema = esquema("correcciones_v28");
        migrar(esquema, "27");
        var jdbc = jdbc(esquema);
        String historial = """
                SELECT "version" FROM flyway_schema_history
                WHERE success AND "version" IN ('26', '27', '28') ORDER BY installed_rank
                """;
        assertThat(jdbc.queryForList(historial, String.class)).containsExactly("27");
        UUID antigua = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO correcciones_produccion (id, valores_anteriores, motivo)
                VALUES (?, '{"aceptadas":null}'::jsonb, 'Carga histórica sin origen')
                """, antigua);

        migrar(esquema, "28");

        assertThat(jdbc.queryForList(historial, String.class)).containsExactly("27", "28");
        assertThat(jdbc.queryForObject("""
                SELECT valores_anteriores = '{"aceptadas":null}'::jsonb
                       AND motivo = 'Carga histórica sin origen'
                       AND registro_id IS NULL AND reporte_id IS NULL AND revision IS NULL
                FROM correcciones_produccion WHERE id = ?
                """, Boolean.class, antigua)).isTrue();
        assertThatThrownBy(() -> jdbc.update("INSERT INTO correcciones_produccion (id) VALUES (?)", UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("chk_correccion_produccion_nueva");
    }

    private void migrar(String esquema, String version) {
        Flyway.configure()
                .dataSource(conexion)
                .schemas(esquema).defaultSchema(esquema)
                .locations("classpath:db/migration")
                .target(version).load().migrate();
    }

    private JdbcTemplate jdbc(String esquema) {
        var dataSource = new DriverManagerDataSource(conexion.getUrl(), conexion.getUsername(), conexion.getPassword());
        dataSource.setSchema(esquema);
        return new JdbcTemplate(dataSource);
    }
}
