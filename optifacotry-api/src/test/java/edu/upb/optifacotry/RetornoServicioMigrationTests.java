package edu.upb.optifacotry;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetornoServicioMigrationTests {
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    static String url;
    static String usuario;
    static String clave;

    @BeforeAll
    static void conectar() {
        url = System.getenv("OPTIFACTORY_API_TEST_DB_URL");
        if (url == null || url.isBlank()) {
            postgres.start();
            url = postgres.getJdbcUrl();
            usuario = postgres.getUsername();
            clave = postgres.getPassword();
        } else {
            usuario = System.getenv().getOrDefault("OPTIFACTORY_TEST_DB_USERNAME", "optifactory_demo");
            clave = System.getenv().getOrDefault("OPTIFACTORY_TEST_DB_PASSWORD", "demo-local-hu01");
        }
    }

    @AfterAll
    static void cerrar() { if (postgres.isRunning()) postgres.stop(); }

    @Test
    void v32ConservaRetornosHistoricosSinInventarResponsables() {
        String esquema = "retorno_v32";
        migrar(esquema, "28");
        var dataSource = new DriverManagerDataSource(url, usuario, clave);
        dataSource.setSchema(esquema);
        var jdbc = new JdbcTemplate(dataSource);
        UUID antiguo = UUID.randomUUID();
        jdbc.update("INSERT INTO retornos_servicio (id, verificaciones) VALUES (?, ?)", antiguo, "Histórico");
        migrar(esquema, "32");
        assertThat(jdbc.queryForObject("SELECT verificaciones FROM retornos_servicio WHERE id = ?", String.class, antiguo))
                .isEqualTo("Histórico");
        assertThat(jdbc.queryForObject("SELECT registrado_por FROM retornos_servicio WHERE id = ?", UUID.class, antiguo)).isNull();
        UUID usuarioId = UUID.randomUUID();
        jdbc.update("INSERT INTO usuarios (id) VALUES (?)", usuarioId);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO verificaciones_retorno_servicio (id, retorno_id, descripcion, resultado, registrado_por, registrado_en)
                VALUES (?, ?, ?, ?, ?, now())
                """, UUID.randomUUID(), antiguo, "Revisión", "INVALIDO", usuarioId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void v33ConservaDecisionesHistoricasYProtegeLasNuevas() {
        String esquema = "decision_v33";
        migrar(esquema, "32");
        var dataSource = new DriverManagerDataSource(url, usuario, clave);
        dataSource.setSchema(esquema);
        var jdbc = new JdbcTemplate(dataSource);
        UUID historica = UUID.randomUUID();
        jdbc.update("INSERT INTO retornos_servicio (id, decision) VALUES (?, ?)", historica, "DECISION ANTIGUA");
        migrar(esquema, "33");
        assertThat(jdbc.queryForObject("SELECT decision FROM retornos_servicio WHERE id = ?", String.class, historica))
                .isEqualTo("DECISION ANTIGUA");
        UUID actor = UUID.randomUUID();
        UUID maquina = UUID.randomUUID();
        UUID intervencion = UUID.randomUUID();
        UUID evaluacion = UUID.randomUUID();
        jdbc.update("INSERT INTO usuarios (id) VALUES (?)", actor);
        jdbc.update("INSERT INTO maquinas (id) VALUES (?)", maquina);
        jdbc.update("INSERT INTO intervenciones (id, maquina_id) VALUES (?, ?)", intervencion, maquina);
        jdbc.update("""
                INSERT INTO retornos_servicio (id, intervencion_id, maquina_id, registrado_por, registrado_en, sin_condiciones_pendientes)
                VALUES (?, ?, ?, ?, now(), true)
                """, evaluacion, intervencion, maquina, actor);
        assertThatThrownBy(() -> jdbc.update("""
                UPDATE retornos_servicio SET decision = 'RECHAZADA', responsable_id = ?, decidido_en = now() WHERE id = ?
                """, actor, evaluacion)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                UPDATE retornos_servicio SET decision = 'APROBADA', restricciones_revisadas = false, responsable_id = ?, decidido_en = now() WHERE id = ?
                """, actor, evaluacion)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void v34NoInventaDisponibilidadHistoricaYValidaElHistorialNuevo() {
        String esquema = "disponibilidad_v34";
        migrar(esquema, "33");
        var dataSource = new DriverManagerDataSource(url, usuario, clave);
        dataSource.setSchema(esquema);
        var jdbc = new JdbcTemplate(dataSource);
        UUID antiguo = UUID.randomUUID();
        jdbc.update("INSERT INTO retornos_servicio (id, decision) VALUES (?, ?)", antiguo, "APROBADA");
        migrar(esquema, "34");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM historial_disponibilidad_retorno", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT decision FROM retornos_servicio WHERE id = ?", String.class, antiguo)).isEqualTo("APROBADA");
        UUID actor = UUID.randomUUID();
        UUID maquina = UUID.randomUUID();
        jdbc.update("INSERT INTO usuarios (id) VALUES (?)", actor);
        jdbc.update("INSERT INTO maquinas (id) VALUES (?)", maquina);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO historial_disponibilidad_retorno (id, maquina_id, evaluacion_id, evento, estado, motivo, responsable_id, ocurrido_en)
                VALUES (?, ?, ?, 'RETORNO_RECHAZADO', 'DISPONIBLE', 'RETORNO_RECHAZADO', ?, now())
                """, UUID.randomUUID(), maquina, antiguo, actor)).isInstanceOf(DataIntegrityViolationException.class);
    }

    private void migrar(String esquema, String version) {
        Flyway.configure().dataSource(url, usuario, clave)
                .schemas(esquema).defaultSchema(esquema).locations("classpath:db/migration")
                .target(version).load().migrate();
    }
}
