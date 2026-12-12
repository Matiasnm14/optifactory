package edu.upb.optifacotry;

import edu.upb.optifacotry.service.ComunicacionFuenteService;
import edu.upb.optifacotry.config.DetectorConexionProgramado;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"optifactory.monitoreo.vigencia-segundos=5",
        "optifactory.integracion.revision-ms=3600000"})
@AutoConfigureMockMvc
@Transactional
class ComunicacionFuenteTests {
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        TestPostgres.configure(registry, "OPTIFACTORY_HU23_TEST_DB_URL", postgres);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entityManager;
    @Autowired ComunicacionFuenteService comunicacion;
    @Autowired DetectorConexionProgramado detector;
    @MockitoSpyBean MaquinaRepository maquinas;
    private UUID fuente;
    private UUID maquina;
    private UUID area, linea, usuario;

    @BeforeEach
    void preparar() {
        area = UUID.randomUUID(); linea = UUID.randomUUID(); usuario = UUID.randomUUID();
        fuente = UUID.randomUUID(); maquina = UUID.randomUUID();
        jdbc.update("insert into areas (id, nombre, activo) values (?, 'HU23', true)", area);
        jdbc.update("insert into lineas (id, area_id, nombre, activo) values (?, ?, 'Línea HU23', true)", linea, area);
        jdbc.update("insert into fuentes_integracion (id, nombre, tipo, tiempo_maximo_silencio) values (?, 'Fuente HU23', 'SIMULADA', interval '2 seconds')", fuente);
        jdbc.update("insert into maquinas (id, codigo, linea_id, fuente_id, identificador_externo, activo) values (?, ?, ?, ?, 'SIM-23', true)",
                maquina, "HU23-" + maquina, linea, fuente);
        jdbc.update("insert into usuarios (id, referencia_autenticacion, areas_ids, activo) values (?, 'hu23', ARRAY[cast(? as uuid)], true)", usuario, area);
        jdbc.update("insert into usuario_roles (id, usuario_id, rol_id, asignado_en) select ?, ?, id, current_timestamp - interval '1 day' from roles where codigo = 'MANTENIMIENTO'", UUID.randomUUID(), usuario);
    }

    @Test
    void pierdeYRecuperaComunicacionSinModificarEstadoOperativo() throws Exception {
        conexion().andExpect(status().isOk()).andExpect(jsonPath("$.comunicacion").value("SIN_DATOS"));
        enviar("SIM-23", "OPERANDO").andExpect(status().isCreated());
        conexion().andExpect(status().isOk()).andExpect(jsonPath("$.comunicacion").value("ACTUALIZADA"))
                .andExpect(jsonPath("$.tiempoMaximoSilencioSegundos").value(2))
                .andExpect(jsonPath("$.ultimaComunicacionValida").isNotEmpty());
        assertThat(cuentaEventos()).isZero();
        entityManager.flush();
        int estadosIniciales = jdbc.queryForObject(
                "select count(*) from historial_estados_operativos where maquina_id = ?", Integer.class, maquina);

        Instant anterior = Instant.now().minusSeconds(10);
        jdbc.update("update fuentes_integracion set ultima_comunicacion_valida = ? where id = ?", Timestamp.from(anterior), fuente);
        entityManager.clear();
        detector.revisar();
        detector.revisar();
        conexion().andExpect(status().isOk()).andExpect(jsonPath("$.comunicacion").value("NO_ACTUALIZADA"))
                .andExpect(jsonPath("$.eventos[0].tipo").value("PERDIDA"));
        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/ultimo-valor", maquina)
                        .param("variable", "temperatura").with(user("hu23")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valor").value(42))
                .andExpect(jsonPath("$.recibidoEn").isNotEmpty());
        assertThat(cuentaEventos()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from historial_estados_operativos where maquina_id = ?", Integer.class, maquina)).isEqualTo(estadosIniciales);

        enviar("INCORRECTO", null).andExpect(status().isUnprocessableEntity());
        assertThat(cuentaEventos()).isEqualTo(1);
        enviar("SIM-23", null).andExpect(status().isCreated());
        conexion().andExpect(status().isOk()).andExpect(jsonPath("$.comunicacion").value("ACTUALIZADA"))
                .andExpect(jsonPath("$.eventos[0].tipo").value("RECUPERACION"))
                .andExpect(jsonPath("$.eventos[1].tipo").value("PERDIDA"));
        assertThat(cuentaEventos()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from historial_estados_operativos where maquina_id = ?", Integer.class, maquina)).isEqualTo(estadosIniciales);
    }

    @Test
    void registraPerdidaYRecuperacionAunqueElDetectorNoAlcanceAEjecutarse() throws Exception {
        Instant anterior = Instant.now().minusSeconds(10);
        jdbc.update("update fuentes_integracion set ultima_comunicacion_valida = ? where id = ?", Timestamp.from(anterior), fuente);
        entityManager.clear();

        enviar("SIM-23", null).andExpect(status().isCreated());
        conexion().andExpect(status().isOk()).andExpect(jsonPath("$.comunicacion").value("ACTUALIZADA"))
                .andExpect(jsonPath("$.eventos[0].tipo").value("RECUPERACION"))
                .andExpect(jsonPath("$.eventos[1].tipo").value("PERDIDA"));
        assertThat(cuentaEventos()).isEqualTo(2);
        detector.revisar();
        assertThat(cuentaEventos()).isEqualTo(2);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void detectorAdelantadoNoRegistraRecuperacionAnteriorALaPerdida() throws Exception {
        var recepcionPausada = new CountDownLatch(1);
        var continuarRecepcion = new CountDownLatch(1);
        var primeraConsulta = new AtomicBoolean(true);
        doAnswer(invocacion -> {
            if (primeraConsulta.compareAndSet(true, false)) {
                recepcionPausada.countDown();
                if (!continuarRecepcion.await(15, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("No se liberó la recepción de prueba");
                }
            }
            return java.util.Optional.ofNullable(entityManager.find(
                    edu.upb.optifacotry.repository.entity.Maquina.class, maquina));
        }).when(maquinas).findById(maquina);

        try (var ejecutor = Executors.newSingleThreadExecutor()) {
            var recepcion = ejecutor.submit(() -> enviar("SIM-23", null));
            try {
                assertThat(recepcionPausada.await(10, TimeUnit.SECONDS)).isTrue();
                Instant pausa = Instant.now();
                jdbc.update("update fuentes_integracion set ultima_comunicacion_valida = ?, estado = 'ACTUALIZADA' where id = ?",
                        Timestamp.from(pausa.minusSeconds(1)), fuente);
                // El mensaje ya inició, pero el detector supera el umbral antes de que se procese.
                Thread.sleep(1200);
                detector.revisar();
                assertThat(cuentaEventos()).isEqualTo(1);
                continuarRecepcion.countDown();
                recepcion.get(10, TimeUnit.SECONDS).andExpect(status().isCreated());

                Instant perdida = jdbc.queryForObject("select ocurrido_en from eventos_conexion where fuente_id = ? and tipo = 'PERDIDA'",
                        Timestamp.class, fuente).toInstant();
                Instant recuperacion = jdbc.queryForObject("select ocurrido_en from eventos_conexion where fuente_id = ? and tipo = 'RECUPERACION'",
                        Timestamp.class, fuente).toInstant();
                assertThat(recuperacion).isAfterOrEqualTo(perdida);
                assertThat(jdbc.queryForObject("select recibido_en from mensajes_recibidos where fuente_id = ? and valido = true",
                        Timestamp.class, fuente).toInstant()).isEqualTo(recuperacion);
                conexion().andExpect(status().isOk()).andExpect(jsonPath("$.eventos[0].tipo").value("RECUPERACION"));
                assertThat(cuentaEventos()).isEqualTo(2);
            } finally {
                continuarRecepcion.countDown();
                ejecutor.shutdown();
                assertThat(ejecutor.awaitTermination(15, TimeUnit.SECONDS)).isTrue();
            }
        } finally {
            reset(maquinas);
            jdbc.update("delete from mediciones_maquina where mensaje_id in (select id from mensajes_recibidos where fuente_id = ?)", fuente);
            jdbc.update("delete from mensajes_recibidos where fuente_id = ?", fuente);
            jdbc.update("delete from eventos_conexion where fuente_id = ?", fuente);
            jdbc.update("delete from maquinas where id = ?", maquina);
            jdbc.update("delete from fuentes_integracion where id = ?", fuente);
            jdbc.update("delete from usuario_roles where usuario_id = ?", usuario);
            jdbc.update("delete from usuarios where id = ?", usuario);
            jdbc.update("delete from lineas where id = ?", linea);
            jdbc.update("delete from alertas where area_id = ?", area);
            jdbc.update("delete from areas where id = ?", area);
        }
    }

    @Test
    void consultaVigenciaSinEsperarAlProgramadorYRespetaPermisos() throws Exception {
        Instant anterior = Instant.now().minusSeconds(10);
        jdbc.update("update fuentes_integracion set ultima_comunicacion_valida = ? where id = ?", Timestamp.from(anterior), fuente);
        conexion().andExpect(status().isOk()).andExpect(jsonPath("$.comunicacion").value("NO_ACTUALIZADA"));
        assertThat(cuentaEventos()).isZero();
        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/conexion", maquina))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/conexion", maquina).with(user("otro")))
                .andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.ResultActions conexion() throws Exception {
        return mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/conexion", maquina).with(user("hu23")));
    }

    private org.springframework.test.web.servlet.ResultActions enviar(String externo, String estado) throws Exception {
        String json = """
                {"fuenteId":"%s","maquinaId":"%s","identificadorExterno":"%s",
                 "variable":"temperatura","valor":42,"estado":%s}
                """.formatted(fuente, maquina, externo, estado == null ? "null" : "\"" + estado + "\"");
        return mvc.perform(post("/api/v1/integracion/simulada/mensajes").with(user("hu23")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private int cuentaEventos() {
        return jdbc.queryForObject("select count(*) from eventos_conexion where fuente_id = ?", Integer.class, fuente);
    }
}
