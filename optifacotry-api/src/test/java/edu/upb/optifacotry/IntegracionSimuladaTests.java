package edu.upb.optifacotry;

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
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class IntegracionSimuladaTests {
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        TestPostgres.configure(registry, "OPTIFACTORY_HU22_TEST_DB_URL", postgres);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    private UUID fuente;
    private UUID maquina;

    @BeforeEach
    void preparar() {
        UUID area = UUID.randomUUID(), linea = UUID.randomUUID(), usuario = UUID.randomUUID();
        fuente = UUID.randomUUID(); maquina = UUID.randomUUID();
        jdbc.update("insert into areas (id, nombre, activo) values (?, 'HU22', true)", area);
        jdbc.update("insert into lineas (id, area_id, nombre, activo) values (?, ?, 'Línea HU22', true)", linea, area);
        jdbc.update("insert into fuentes_integracion (id, nombre, tipo) values (?, 'Simulador HU22', 'SIMULADA')", fuente);
        jdbc.update("insert into maquinas (id, codigo, linea_id, fuente_id, identificador_externo, activo) values (?, ?, ?, ?, 'SIM-01', true)",
                maquina, "HU22-" + maquina, linea, fuente);
        jdbc.update("insert into usuarios (id, referencia_autenticacion, areas_ids, activo) values (?, 'hu22', ARRAY[cast(? as uuid)], true)", usuario, area);
        jdbc.update("insert into usuario_roles (id, usuario_id, rol_id, asignado_en) select ?, ?, id, current_timestamp - interval '1 day' from roles where codigo = 'MANTENIMIENTO'", UUID.randomUUID(), usuario);
    }

    @Test
    void conservaUltimoDatoValidoAnteErrorYRecepcionFueraDeOrden() throws Exception {
        mvc.perform(get("/api/v1/integracion/simulada/maquinas").with(user("hu22")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(maquina.toString()));
        Instant reciente = Instant.now().minusSeconds(10);
        Instant antiguo = reciente.minusSeconds(300);
        enviar(mensaje(fuente, maquina, "SIM-01", 42, reciente)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.valido").value(true))
                .andExpect(jsonPath("$.valor").value(42))
                .andExpect(jsonPath("$.unidad").value("°C"))
                .andExpect(jsonPath("$.origenEn").value(reciente.toString()))
                .andExpect(jsonPath("$.recibidoEn").isNotEmpty());
        enviar(mensaje(fuente, maquina, "OTRA", 99, Instant.now().minusSeconds(5)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("Identificador de máquina incorrecto"));
        UUID invalidoId = jdbc.queryForObject("select id from mensajes_recibidos where maquina_id = ? and valido = false", UUID.class, maquina);
        mvc.perform(post("/api/v1/mediciones-maquina").with(user("hu22")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mensajeId\":\"" + invalidoId + "\",\"variable\":\"temperatura\",\"valor\":99}"))
                .andExpect(status().isConflict());
        enviar(mensaje(fuente, maquina, "SIM-01", 11, antiguo)).andExpect(status().isCreated());

        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/ultimo-valor", maquina)
                        .param("variable", "temperatura").with(user("hu22")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valor").value(42));
        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/mensajes", maquina).with(user("hu22")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].valido").value(true))
                .andExpect(jsonPath("$[1].valido").value(false));
        Integer mediciones = jdbc.queryForObject("select count(*) from mediciones_maquina where mensaje_id in (select id from mensajes_recibidos where maquina_id = ?)", Integer.class, maquina);
        assertThat(mediciones).isEqualTo(2);
        assertThat(jdbc.queryForObject("select ultima_comunicacion_valida from fuentes_integracion where id = ?",
                java.sql.Timestamp.class, fuente)).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from historial_estados_operativos where maquina_id = ? and linea_id is null and tipo_fuente = 'SIMULADA' and estado = 'OPERANDO'",
                Integer.class, maquina)).isEqualTo(2);
    }

    @Test
    void exigeSesionRolAreaYCrsf() throws Exception {
        String dato = mensaje(fuente, maquina, "SIM-01", 12, Instant.now().minusSeconds(5));
        mvc.perform(post("/api/v1/integracion/simulada/mensajes").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(dato))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/integracion/simulada/mensajes").with(user("hu22"))
                        .contentType(MediaType.APPLICATION_JSON).content(dato)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/integracion/simulada/mensajes").with(user("otro"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(dato))
                .andExpect(status().isForbidden());
        UUID otraArea = UUID.randomUUID(), otraLinea = UUID.randomUUID(), otraMaquina = UUID.randomUUID();
        jdbc.update("insert into areas (id, nombre, activo) values (?, 'Otra área', true)", otraArea);
        jdbc.update("insert into lineas (id, area_id, nombre, activo) values (?, ?, 'Otra línea', true)", otraLinea, otraArea);
        jdbc.update("insert into maquinas (id, codigo, linea_id, fuente_id, identificador_externo, activo) values (?, ?, ?, ?, 'SIM-01', true)",
                otraMaquina, "HU22-" + otraMaquina, otraLinea, fuente);
        enviar(mensaje(fuente, otraMaquina, "SIM-01", 12, Instant.now().minusSeconds(5)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/mensajes", otraMaquina)
                        .with(user("hu22"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/integracion/simulada/maquinas").with(user("hu22")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        assertThat(jdbc.queryForObject("select count(*) from mensajes_recibidos where maquina_id = ?",
                Integer.class, otraMaquina)).isZero();
    }

    @Test
    void registraFuenteIncorrectaSinMedicionYExponeLaVista() throws Exception {
        enviar(mensaje(UUID.randomUUID(), maquina, "SIM-01", 25, Instant.now().minusSeconds(5)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.valido").value(false))
                .andExpect(jsonPath("$.error").value("Fuente simulada inexistente o incorrecta"));
        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/mensajes", maquina)
                        .with(user("hu22"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].error").value("Fuente simulada inexistente o incorrecta"));
        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/ultimo-valor", maquina)
                        .param("variable", "temperatura").with(user("hu22"))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select ultima_comunicacion_valida from fuentes_integracion where id = ?",
                java.sql.Timestamp.class, fuente)).isNull();
        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/ultimo-valor", maquina)
                        .param("variable", " ").with(user("hu22"))).andExpect(status().isBadRequest());
        mvc.perform(get("/integracion/").with(user("hu22")))
                .andExpect(status().isOk()).andExpect(forwardedUrl("/integracion/index.html"));
        jdbc.update("update fuentes_integracion set tipo = 'EXTERNA' where id = ?", fuente);
        mvc.perform(get("/api/v1/integracion/simulada/maquinas").with(user("hu22")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void recibeVariasMedicionesYBloqueaEscriturasGenericas() throws Exception {
        String dato = """
                {"fuenteId":"%s","maquinaId":"%s","identificadorExterno":"SIM-01",
                 "mediciones":[{"variable":"temperatura","valor":42,"unidad":"°C"},
                               {"variable":"presion","valor":8,"unidad":"bar"}],
                 "estado":"DETENIDA"}
                """.formatted(fuente, maquina);
        enviar(dato).andExpect(status().isCreated())
                .andExpect(jsonPath("$.mediciones.length()").value(2))
                .andExpect(jsonPath("$.mediciones[1].valor").value(8));
        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/ultimo-valor", maquina)
                        .param("variable", "presion").with(user("hu22")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valor").value(8));
        assertThat(jdbc.queryForObject("select count(*) from mediciones_maquina where mensaje_id in (select id from mensajes_recibidos where maquina_id = ?)",
                Integer.class, maquina)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from historial_estados_operativos where maquina_id = ? and linea_id is null and estado = 'DETENIDA'",
                Integer.class, maquina)).isEqualTo(1);
        mvc.perform(get("/api/v1/maquinas/{id}/ficha", maquina).with(user("hu22")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ultimoEstadoRegistrado.estado").value("DETENIDA"));
        UUID mensajeId = jdbc.queryForObject("select id from mensajes_recibidos where maquina_id = ?", UUID.class, maquina);
        UUID medicionId = jdbc.queryForObject("select id from mediciones_maquina where mensaje_id = ? and variable = 'temperatura'", UUID.class, mensajeId);
        mvc.perform(post("/api/v1/mediciones-maquina").with(user("hu22")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mensajeId\":\"" + mensajeId + "\",\"variable\":\"otra\",\"valor\":99}"))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/v1/mediciones-maquina/{id}", medicionId).with(user("hu22")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mensajeId\":\"" + mensajeId + "\",\"variable\":\"temperatura\",\"valor\":99}"))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/v1/mediciones-maquina/{id}", medicionId).with(user("hu22")).with(csrf()))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/integracion/simulada/maquinas/{id}/ultimo-valor", maquina)
                        .param("variable", "temperatura").with(user("hu22")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valor").value(42));
    }

    @Test
    void fichaConservaEstadoMasRecientePorOrigenAunqueLlegueUnMensajeAtrasado() throws Exception {
        Instant reciente = Instant.now().minusSeconds(30);
        Instant antiguo = reciente.minusSeconds(300);
        enviar(mensajeEstado("OPERANDO", reciente)).andExpect(status().isCreated());
        enviar(mensajeEstado("DETENIDA", antiguo)).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/maquinas/{id}/ficha", maquina).with(user("hu22")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ultimoEstadoRegistrado.estado").value("OPERANDO"))
                .andExpect(jsonPath("$.ultimoEstadoRegistrado.origenEn").value(reciente.toString()));
        enviar(mensajeEstado("DISPONIBLE", null)).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/maquinas/{id}/ficha", maquina).with(user("hu22")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ultimoEstadoRegistrado.estado").value("DISPONIBLE"));
    }

    private String mensajeEstado(String estado, Instant origen) {
        String fecha = origen == null ? "null" : "\"" + origen + "\"";
        return """
                {"fuenteId":"%s","maquinaId":"%s","identificadorExterno":"SIM-01",
                 "estado":"%s","origenEn":%s}
                """.formatted(fuente, maquina, estado, fecha);
    }

    private org.springframework.test.web.servlet.ResultActions enviar(String body) throws Exception {
        return mvc.perform(post("/api/v1/integracion/simulada/mensajes").with(user("hu22"))
                .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String mensaje(UUID fuenteId, UUID maquinaId, String externo, int valor, Instant origen) {
        return """
                {"fuenteId":"%s","maquinaId":"%s","identificadorExterno":"%s",
                 "variable":"temperatura","valor":%d,"unidad":"°C","estado":"OPERANDO","origenEn":"%s"}
                """.formatted(fuenteId, maquinaId, externo, valor, origen);
    }
}
