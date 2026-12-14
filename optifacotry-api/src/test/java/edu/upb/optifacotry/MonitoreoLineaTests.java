package edu.upb.optifacotry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.springframework.dao.DataIntegrityViolationException;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

@SpringBootTest(properties = {
        "optifactory.monitoreo.vigencia-segundos=300",
        "spring.security.user.name=supervisor-hu01",
        "spring.security.user.password=login-test-local"
})
@AutoConfigureMockMvc
@Transactional(isolation = Isolation.REPEATABLE_READ)
class MonitoreoLineaTests {
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        TestPostgres.configure(registry, "OPTIFACTORY_HU01_TEST_DB_URL", postgres);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;

    private UUID area;
    private UUID supervisor;
    private Instant ahora;

    @BeforeEach
    void preparar() {
        ahora = Instant.now();
        area = area();
        supervisor = UUID.randomUUID();
        jdbc.update("""
                insert into usuarios (id, referencia_autenticacion, areas_ids, activo)
                values (?, 'supervisor-hu01', ARRAY[cast(? as uuid)], true)
                """, supervisor, area);
        jdbc.update("""
                insert into usuario_roles (id, usuario_id, rol_id, asignado_en)
                select ?, ?, id, current_timestamp - interval '1 day' from roles where codigo = 'SUPERVISION_PRODUCCION'
                """, UUID.randomUUID(), supervisor);
    }

    @Test
    void ingresoPersonalizadoConservaCsrfYLaSesionRealDeSpring() throws Exception {
        mvc.perform(get("/login")).andExpect(status().isOk()).andExpect(forwardedUrl("/acceso/index.html"));
        mvc.perform(get("/acceso/index.html")).andExpect(status().isOk());
        mvc.perform(get("/acceso/app.css")).andExpect(status().isOk());
        mvc.perform(get("/acceso/app.js")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/sesion")).andExpect(status().isUnauthorized());
        mvc.perform(post("/login").param("username", "supervisor-hu01")
                        .param("password", "login-test-local"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/login").with(csrf()).param("username", "supervisor-hu01").param("password", "incorrecta"))
                .andExpect(redirectedUrl("/login?error"));

        var csrfResult = mvc.perform(get("/login/csrf")).andExpect(status().isOk()).andReturn();
        var token = json.readTree(csrfResult.getResponse().getContentAsByteArray());
        var anonymous = (MockHttpSession) csrfResult.getRequest().getSession(false);
        var success = mvc.perform(post("/login").session(anonymous)
                        .param(token.path("parameterName").asText(), token.path("token").asText())
                        .param("username", "supervisor-hu01").param("password", "login-test-local"))
                .andExpect(redirectedUrl("/monitoreo/")).andReturn();
        var authenticated = (MockHttpSession) success.getRequest().getSession(false);
        mvc.perform(get("/api/v1/sesion").session(authenticated)).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuarioId").value(supervisor.toString()));
        mvc.perform(post("/logout").session(authenticated)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(authenticated).with(csrf())).andExpect(status().isNoContent());
        assertThat(authenticated.isInvalid()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"logout", "expired"})
    void avisoDeSesionPermiteReingresarAlPanel(String aviso) throws Exception {
        var navegador = new MockHttpSession();
        mvc.perform(get("/login?" + aviso).session(navegador))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/acceso/index.html"));

        var csrfResult = mvc.perform(get("/login/csrf").session(navegador))
                .andExpect(status().isOk()).andReturn();
        var token = json.readTree(csrfResult.getResponse().getContentAsByteArray());
        var ingreso = mvc.perform(post("/login").session(navegador)
                        .param(token.path("parameterName").asText(), token.path("token").asText())
                        .param("username", "supervisor-hu01").param("password", "login-test-local"))
                .andExpect(redirectedUrl("/monitoreo/")).andReturn();

        var sesion = (MockHttpSession) ingreso.getRequest().getSession(false);
        mvc.perform(get("/monitoreo/").session(sesion))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/monitoreo/index.html"));
    }

    @Test
    void muestraEstadoManualYOrdenActivaConAccesoAlDetalle() throws Exception {
        UUID linea = linea(area, "Envasado");
        estado(linea, "OPERANDO", "MANUAL", null, ahora.minusSeconds(20), ahora.minusSeconds(10));
        orden(linea, "EN_PRODUCCION");
        orden(linea, "PROGRAMADA");
        orden(linea, "CERRADA");

        detalle(linea).andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Envasado"))
                .andExpect(jsonPath("$.estado").value("OPERANDO"))
                .andExpect(jsonPath("$.tipoFuente").value("MANUAL"))
                .andExpect(jsonPath("$.fuenteId").isEmpty())
                .andExpect(jsonPath("$.ultimaActualizacion").isNotEmpty())
                .andExpect(jsonPath("$.recibidoEn").isNotEmpty())
                .andExpect(jsonPath("$.vigencia").value("VIGENTE"))
                .andExpect(jsonPath("$.comunicacion").value("NO_APLICA"))
                .andExpect(jsonPath("$.ordenesActivas", hasSize(1)))
                .andExpect(jsonPath("$.ordenesActivas[0].estado").value("EN_PRODUCCION"))
                .andExpect(jsonPath("$.conflictoOrdenesActivas").value(false))
                .andExpect(jsonPath("$.detalleUrl").value("/api/v1/lineas/" + linea + "/estado"));
    }

    @Test
    void sinEstadoNoInventaDisponibilidadNiOrden() throws Exception {
        UUID linea = linea(area, "Sin observaciones");
        detalle(linea).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("SIN_DATOS"))
                .andExpect(jsonPath("$.vigencia").value("SIN_DATOS"))
                .andExpect(jsonPath("$.ultimaActualizacion").isEmpty())
                .andExpect(jsonPath("$.ordenesActivas", hasSize(0)));
    }

    @Test
    void filtraAreasAntesDePaginarYContar() throws Exception {
        linea(area, "B");
        linea(area, "A");
        UUID ajena = area();
        UUID lineaAjena = linea(ajena, "Ajena");
        linea(null, "Sin área");

        mvc.perform(get("/api/v1/lineas/estados").with(user("supervisor-hu01"))
                        .param("areaId", area.toString()).param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].nombre").value("A"))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get("/api/v1/lineas/estados").with(user("supervisor-hu01"))
                        .param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].nombre").value("B"))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get("/api/v1/lineas/estados").with(user("supervisor-hu01"))
                        .param("areaId", area.toString()).param("sort", "nombre,desc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].nombre").value("B"))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get("/api/v1/lineas/estados").with(user("supervisor-hu01"))
                        .param("areaId", ajena.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page.totalElements").value(0));
        detalle(lineaAjena).andExpect(status().isNotFound());
        detalle(UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    void exigeAutenticacionCuentaActivaYRolVigente() throws Exception {
        UUID linea = linea(area, "Protegida");
        mvc.perform(get("/api/v1/lineas/estados").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/lineas/{id}/estado", linea).with(user("desconocido").roles("SUPERVISION_PRODUCCION")))
                .andExpect(status().isForbidden());
        jdbc.update("update usuarios set activo = false where id = ?", supervisor);
        detalle(linea).andExpect(status().isForbidden());
        jdbc.update("update usuarios set activo = true where id = ?", supervisor);
        jdbc.update("update usuario_roles set retirado_en = current_timestamp where usuario_id = ?", supervisor);
        detalle(linea).andExpect(status().isForbidden());
    }

    @Test
    void conservaEstadoAlPerderComunicacionYUsaLimiteDeLaFuente() throws Exception {
        UUID linea = linea(area, "Integrada");
        UUID mensaje = mensaje(linea, true, "30 seconds", ahora.minusSeconds(90));
        estado(linea, "OPERANDO", "INTEGRADA", mensaje, ahora.minusSeconds(90), ahora.minusSeconds(90));

        detalle(linea).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("OPERANDO"))
                .andExpect(jsonPath("$.tipoFuente").value("INTEGRADA"))
                .andExpect(jsonPath("$.fuenteNombre").value("Simulador"))
                .andExpect(jsonPath("$.vigencia").value("ULTIMO_ESTADO_CONOCIDO"))
                .andExpect(jsonPath("$.comunicacion").value("NO_ACTUALIZADA"));
        jdbc.update("""
                update fuentes_integracion set ultima_comunicacion_valida = ?
                where id = (select fuente_id from mensajes_recibidos where id = ?)
                """, Timestamp.from(ahora), mensaje);
        detalle(linea).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("OPERANDO"))
                .andExpect(jsonPath("$.vigencia").value("ULTIMO_ESTADO_CONOCIDO"))
                .andExpect(jsonPath("$.comunicacion").value("ACTUALIZADA"));
    }

    @Test
    void mensajeInvalidoYDatosFueraDeOrdenNoReemplazanUltimoValido() throws Exception {
        UUID linea = linea(area, "Eventos");
        UUID valido = mensaje(linea, true, "5 minutes", ahora.minusSeconds(10));
        UUID invalido = mensaje(linea, false, "5 minutes", ahora);
        estado(linea, "OPERANDO", "INTEGRADA", valido, ahora.minusSeconds(20), ahora.minusSeconds(10));
        estado(linea, "DETENIDA", "INTEGRADA", invalido, ahora.minusSeconds(1), ahora);
        estado(linea, "DISPONIBLE", "MANUAL", null, ahora.minusSeconds(100), ahora);
        estado(linea, "DETENIDA", "MANUAL", null, ahora.plusSeconds(100), ahora);

        detalle(linea).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("OPERANDO"))
                .andExpect(jsonPath("$.vigencia").value("VIGENTE"))
                .andExpect(jsonPath("$.comunicacion").value("ACTUALIZADA"));
    }

    @Test
    void noExponeUnaFuenteDeOtraLineaNiExtrapolaUnaMaquina() throws Exception {
        UUID linea = linea(area, "Propia");
        UUID otra = linea(area(), "Ajena");
        UUID mensaje = mensaje(otra, true, "5 minutes", ahora);
        estado(linea, "OPERANDO", "INTEGRADA", mensaje, ahora, ahora);
        UUID maquina = jdbc.queryForObject("select maquina_id from mensajes_recibidos where id = ?", UUID.class, mensaje);
        UUID manual = estado(linea, "DETENIDA", "MANUAL", null, ahora, ahora);
        jdbc.update("update historial_estados_operativos set maquina_id = ? where id = ?", maquina, manual);
        estado(null, "DETENIDA", "INTEGRADA", mensaje, ahora, ahora);

        detalle(linea).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("SIN_DATOS"))
                .andExpect(jsonPath("$.fuenteNombre").isEmpty());
    }

    @Test
    void advierteMultiplesOrdenesActivasSinElegirUnaArbitrariamente() throws Exception {
        UUID linea = linea(area, "Conflicto");
        orden(linea, "EN_PRODUCCION");
        orden(linea, "PAUSADA");
        orden(linea, "FINALIZADA");
        detalle(linea).andExpect(status().isOk())
                .andExpect(jsonPath("$.ordenesActivas", hasSize(2)))
                .andExpect(jsonPath("$.conflictoOrdenesActivas").value(true));
    }

    @Test
    void conservaManualVencidoYUsaRecepcionSiFaltaOrigen() throws Exception {
        UUID linea = linea(area, "Manual antiguo");
        estado(linea, "DETENIDA", "MANUAL", null, null, ahora.minusSeconds(400));
        detalle(linea).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DETENIDA"))
                .andExpect(jsonPath("$.ultimaActualizacion").isNotEmpty())
                .andExpect(jsonPath("$.vigencia").value("ULTIMO_ESTADO_CONOCIDO"))
                .andExpect(jsonPath("$.comunicacion").value("NO_APLICA"));
    }

    @Test
    void usaConfiguracionGeneralSiFuenteNoTieneIntervalo() throws Exception {
        UUID linea = linea(area, "Sin intervalo");
        UUID mensaje = mensaje(linea, true, null, ahora.minusSeconds(90));
        estado(linea, "DISPONIBLE", "INTEGRADA", mensaje, null, ahora.minusSeconds(90));
        detalle(linea).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DISPONIBLE"))
                .andExpect(jsonPath("$.vigencia").value("VIGENTE"));
    }

    @Test
    void rechazaParametrosInvalidos() throws Exception {
        mvc.perform(get("/api/v1/lineas/estados").with(user("supervisor-hu01"))
                        .param("areaId", "no-es-uuid"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/lineas/estados").with(user("supervisor-hu01"))
                        .param("sort", "estado,asc"))
                .andExpect(status().isBadRequest());
    }

    private ResultActions detalle(UUID linea) throws Exception {
        return mvc.perform(get("/api/v1/lineas/{id}/estado", linea).with(user("supervisor-hu01")));
    }

    @Test
    void registroManualConservaHistorialYUsaIdentidadDelServidor() throws Exception {
        UUID linea = linea(area, "Observación manual");
        for (String codigo : new String[]{"OPERANDO", "DETENIDA", "DISPONIBLE"}) {
            mvc.perform(post("/api/v1/lineas/{id}/estado", linea).with(user("supervisor-hu01")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"" + codigo + "\"}"))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.estado").value(codigo))
                    .andExpect(jsonPath("$.tipoFuente").value("MANUAL"))
                    .andExpect(jsonPath("$.responsableId").value(supervisor.toString()));
        }
        assertThat(jdbc.queryForObject("select count(*) from historial_estados_operativos where linea_id = ?", Integer.class, linea)).isEqualTo(3);
        detalle(linea).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("DISPONIBLE"));
    }

    @Test
    void registroRechazaCodigoInvalidoFaltaCsrfAreaAjenaYLineaInactiva() throws Exception {
        UUID linea = linea(area, "Validaciones");
        mvc.perform(post("/api/v1/lineas/{id}/estado", linea).with(user("supervisor-hu01"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"OPERANDO\"}"))
                .andExpect(status().isForbidden());
        for (String body : new String[]{"{}", "{\"estado\":\"DESCONECTADA\"}", "{\"estado\":\"SIN_DATOS\"}"}) {
            mvc.perform(post("/api/v1/lineas/{id}/estado", linea).with(user("supervisor-hu01")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        UUID ajena = linea(area(), "Ajena");
        mvc.perform(post("/api/v1/lineas/{id}/estado", ajena).with(user("supervisor-hu01")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"OPERANDO\"}"))
                .andExpect(status().isNotFound());
        jdbc.update("update lineas set activo = false where id = ?", linea);
        mvc.perform(post("/api/v1/lineas/{id}/estado", linea).with(user("supervisor-hu01")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"OPERANDO\"}"))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from historial_estados_operativos where linea_id = ?", Integer.class, linea)).isZero();
    }

    @Test
    void baseDeDatosImpideCodigosNoAcordados() {
        UUID linea = linea(area, "Contrato persistido");
        assertThatThrownBy(() -> estado(linea, "DESCONECTADA", "MANUAL", null, ahora, ahora))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void baseDeDatosImpideFuentesNoAcordadas() {
        UUID linea = linea(area, "Fuente inválida");
        assertThatThrownBy(() -> estado(linea, "OPERANDO", "DESCONOCIDA", null, ahora, ahora))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void vistaRequiereSesionYApiNoRedirigeAlLogin() throws Exception {
        mvc.perform(get("/monitoreo/").accept(MediaType.TEXT_HTML)).andExpect(status().is3xxRedirection());
        mvc.perform(get("/api/v1/lineas/estados")).andExpect(status().isUnauthorized());
        mvc.perform(get("/monitoreo/").with(user("supervisor-hu01")))
                .andExpect(status().isOk()).andExpect(forwardedUrl("/monitoreo/index.html"));
    }

    private UUID area() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into areas (id, nombre, activo) values (?, 'Área HU01', true)", id);
        return id;
    }

    private UUID linea(UUID areaId, String nombre) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into lineas (id, area_id, nombre, activo) values (?, ?, ?, true)", id, areaId, nombre);
        return id;
    }

    private UUID estado(UUID linea, String estado, String tipo, UUID mensaje, Instant origen, Instant recibido) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into historial_estados_operativos
                (id, linea_id, estado, tipo_fuente, mensaje_id, responsable_id, origen_en, recibido_en)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, linea, estado, tipo, mensaje, supervisor,
                origen == null ? null : Timestamp.from(origen), Timestamp.from(recibido));
        return id;
    }

    private UUID mensaje(UUID linea, boolean valido, String intervalo, Instant recibido) {
        UUID fuente = UUID.randomUUID();
        UUID maquina = UUID.randomUUID();
        UUID mensaje = UUID.randomUUID();
        jdbc.update("""
                insert into fuentes_integracion (id, nombre, tiempo_maximo_silencio, ultima_comunicacion_valida)
                values (?, 'Simulador', cast(? as interval), ?)
                """, fuente, intervalo, Timestamp.from(recibido));
        jdbc.update("insert into maquinas (id, linea_id, fuente_id) values (?, ?, ?)", maquina, linea, fuente);
        jdbc.update("""
                insert into mensajes_recibidos (id, maquina_id, fuente_id, valido, recibido_en)
                values (?, ?, ?, ?, ?)
                """, mensaje, maquina, fuente, valido, Timestamp.from(recibido));
        return mensaje;
    }

    private void orden(UUID linea, String estado) {
        UUID id = UUID.randomUUID();
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from information_schema.columns where table_schema = current_schema() and table_name = 'ordenes_produccion' and column_name = 'area_id')",
                Boolean.class))) {
            UUID areaOrden = jdbc.queryForObject("select area_id from lineas where id = ?", UUID.class, linea);
            jdbc.update("insert into ordenes_produccion (id, codigo, linea_id, area_id, estado) values (?, ?, ?, ?, ?)",
                    id, "OP-" + id, linea, areaOrden, estado);
        } else {
            jdbc.update("insert into ordenes_produccion (id, codigo, linea_id, estado) values (?, ?, ?, ?)",
                    id, "OP-" + id, linea, estado);
        }
    }
}
