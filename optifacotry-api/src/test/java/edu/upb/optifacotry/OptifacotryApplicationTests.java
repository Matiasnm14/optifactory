package edu.upb.optifacotry;

import edu.upb.optifacotry.repository.repos.AdjuntoRepository;
import edu.upb.optifacotry.repository.entity.MensajeRecibido;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import edu.upb.optifacotry.repository.repos.MensajeRecibidoRepository;
import edu.upb.optifacotry.repository.repos.ReporteSeguridadRepository;
import edu.upb.optifacotry.repository.repos.RolRepository;
import edu.upb.optifacotry.repository.repos.UsuarioRepository;
import edu.upb.optifacotry.service.PersonaService;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import javax.sql.DataSource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"optifactory.security.bootstrap-admin=administrador",
		"spring.security.user.name=administrador",
		"spring.security.user.password=clave-de-prueba"
})
@AutoConfigureMockMvc
class OptifacotryApplicationTests {
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

	@DynamicPropertySource
	static void postgres(DynamicPropertyRegistry registry) {
		TestPostgres.configure(registry, "OPTIFACTORY_API_TEST_DB_URL", postgres);
	}

	@Autowired
	MockMvc mvc;

	@Autowired
	DataSource dataSource;

	@Autowired
	JsonMapper jsonMapper;

	@Autowired
	ReporteSeguridadRepository reportes;

	@Autowired
	AdjuntoRepository adjuntos;

	@Autowired
	RolRepository roles;

	@Autowired
	UsuarioRepository usuarios;

	@Autowired
	MaquinaRepository maquinas;

	@Autowired
	MensajeRecibidoRepository mensajes;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	PersonaService personas;

	private String areaPruebas;

	@BeforeEach
	void prepararCuentaOperativa() throws Exception {
		var cuentas = usuarios.findTop2ByReferenciaAutenticacion("operador");
		if (!cuentas.isEmpty()) {
			areaPruebas = cuentas.getFirst().getAreasIds()[0].toString();
			return;
		}
		areaPruebas = altaArea("Área de pruebas");
		String operador = altaUsuario("operador", areaPruebas, true);
		for (String codigo : new String[]{"OPERACION", "SUPERVISION_PRODUCCION", "PERSONAL", "CALIDAD",
				"AMBIENTE", "RESPONSABLE_MANTENIMIENTO", "INVENTARIO"}) {
			asignarRol(operador, codigo);
		}
	}

	@Test
	void contextLoads() {
	}

	@Test
    void produccionConsultaLaUltimaPrevisionYLasAusenciasSegunSuArea() throws Exception {
        String area = altaArea("Área previsión producción");
        String areaAjena = altaArea("Área ajena previsión");
        var supervisor = usuarioDeArea("prevision-supervisor-" + UUID.randomUUID(), area, "SUPERVISION_PRODUCCION");
        var ajeno = usuarioDeArea("prevision-ajeno-" + UUID.randomUUID(), areaAjena, "SUPERVISION_PRODUCCION");
        var tecnico = usuarioDeArea("prevision-tecnico-" + UUID.randomUUID(), area, "MANTENIMIENTO");
        var responsable = usuarioDeArea("prevision-responsable-" + UUID.randomUUID(), area, "RESPONSABLE_MANTENIMIENTO");
        String linea = altaComo("lineas", """
                {"nombre":"Línea previsión","areaId":"%s","activo":true}
                """.formatted(area), responsable).path("id").asText();
        String maquina = altaComo("maquinas", """
                {"codigo":"%s","nombre":"Equipo previsión","lineaId":"%s","activo":true}
                """.formatted("PRE-" + UUID.randomUUID(), linea), responsable).path("id").asText();
        UUID prevista = UUID.randomUUID();
        UUID sinPrevision = UUID.randomUUID();
        jdbc.update("INSERT INTO intervenciones (id, maquina_id, estado) VALUES (?, ?, 'EN_CURSO')", prevista, UUID.fromString(maquina));
        jdbc.update("INSERT INTO intervenciones (id, maquina_id, estado) VALUES (?, ?, 'ASIGNADA')", sinPrevision, UUID.fromString(maquina));
        String rutaEstimaciones = "/api/v1/estimaciones-reparacion";
        String inicialJson = mvc.perform(post(rutaEstimaciones).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"intervencionId":"%s","finalizacionEstimada":"2027-01-15T12:00:00Z"}
                        """.formatted(prevista))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String idInicial = jsonMapper.readTree(inicialJson).path("id").asText();
        mvc.perform(put(rutaEstimaciones + "/{id}", idInicial).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"finalizacionEstimada":"2027-01-16T12:00:00Z","motivo":"Espera de repuesto"}
                        """)).andExpect(status().isOk());
        jdbc.update("UPDATE estimaciones_reparacion SET registrada_en = ? WHERE intervencion_id = ?",
                Timestamp.from(Instant.parse("2027-01-01T00:00:00Z")), prevista);
        String ruta = "/api/v1/intervenciones/previsiones-reparacion";
        String respuesta = mvc.perform(get(ruta).with(supervisor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2)).andReturn().getResponse().getContentAsString();
        JsonNode items = jsonMapper.readTree(respuesta).path("content");
        JsonNode conFecha = StreamSupport.stream(items.spliterator(), false)
                .filter(i -> i.path("intervencionId").asText().equals(prevista.toString())).findFirst().orElseThrow();
        assertThat(conFecha.path("situacion").asText()).isEqualTo("PREVISTA");
        assertThat(conFecha.path("finalizacionPrevista").asText()).isEqualTo("2027-01-16T12:00:00Z");
        assertThat(conFecha.path("maquinaNombre").asText()).isEqualTo("Equipo previsión");
        assertThat(StreamSupport.stream(items.spliterator(), false)
                .filter(i -> i.path("intervencionId").asText().equals(sinPrevision.toString()))
                .findFirst().orElseThrow().path("situacion").asText()).isEqualTo("SIN_ESTIMACION");
        mvc.perform(get(ruta).param("size", "1").with(supervisor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2)).andExpect(jsonPath("$.page.totalPages").value(2));
        mvc.perform(get(ruta).with(ajeno)).andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(get(ruta).with(tecnico)).andExpect(status().isForbidden());
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        UUID ordenAjena = UUID.randomUUID();
        jdbc.update("INSERT INTO ordenes_produccion (id, area_id) VALUES (?, ?)", ordenAjena, UUID.fromString(areaAjena));
        UUID parada = UUID.randomUUID();
        jdbc.update("INSERT INTO paradas (id, maquina_id, orden_id, descripcion) VALUES (?, ?, ?, ?)",
                parada, UUID.fromString(maquina), ordenAjena, "Parada fuera de área");
        UUID solicitud = UUID.randomUUID();
        jdbc.update("INSERT INTO solicitudes_mantenimiento (id, maquina_id, parada_id) VALUES (?, ?, ?)",
                solicitud, UUID.fromString(maquina), parada);
        jdbc.update("UPDATE intervenciones SET solicitud_id = ? WHERE id = ?", solicitud, prevista);
        mvc.perform(get(ruta).with(supervisor)).andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1));
    }

    private JsonNode disponibilidadDe(String maquina, RequestPostProcessor actor) throws Exception {
        String respuesta = mvc.perform(get("/api/v1/maquinas/disponibilidad-retorno").param("size", "100").with(actor))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return StreamSupport.stream(jsonMapper.readTree(respuesta).path("content").spliterator(), false)
                .filter(e -> e.path("maquinaId").asText().equals(maquina)).findFirst().orElseThrow();
    }

    @Test
    void disponibilidadDeRetornoConservaHistorialYRevalidaRestricciones() throws Exception {
        String area = altaArea("Área disponibilidad retorno");
        String areaAjena = altaArea("Área ajena disponibilidad");
        String identidad = "disponibilidad-responsable-" + UUID.randomUUID();
        String responsableId = altaUsuario(identidad, area, true);
        asignarRol(responsableId, "RESPONSABLE_MANTENIMIENTO");
        var responsable = user(identidad);
        var tecnico = usuarioDeArea("disponibilidad-tecnico-" + UUID.randomUUID(), area, "MANTENIMIENTO");
        var produccion = usuarioDeArea("disponibilidad-operacion-" + UUID.randomUUID(), area, "OPERACION");
        var ajeno = usuarioDeArea("disponibilidad-ajeno-" + UUID.randomUUID(), areaAjena, "SUPERVISION_PRODUCCION");
        String linea = altaComo("lineas", """
                {"nombre":"Línea disponibilidad","areaId":"%s","activo":true}
                """.formatted(area), responsable).path("id").asText();
        String maquina = altaComo("maquinas", """
                {"codigo":"%s","nombre":"Equipo disponibilidad","lineaId":"%s","activo":true}
                """.formatted("DISP-" + UUID.randomUUID(), linea), responsable).path("id").asText();
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("SIN_REGISTRO");
        UUID intervencion = UUID.randomUUID();
        jdbc.update("INSERT INTO intervenciones (id, maquina_id, estado, verificacion, resultado) VALUES (?, ?, 'COMPLETADA', 'Revisado', 'Reparado')", intervencion, UUID.fromString(maquina));
        jdbc.update("""
                INSERT INTO trabajos_intervencion (id, intervencion_id, clave_operacion, diagnostico, actividades, responsable_id, registrado_en)
                VALUES (?, ?, ?, 'Falla', 'Reparación', ?, now())
                """, UUID.randomUUID(), intervencion, UUID.randomUUID(), UUID.fromString(responsableId));
        String ruta = "/api/v1/retornos-servicio/evaluaciones";
        String base = """
                {"maquinaId":"%s","intervencionId":"%s","sinCondicionesPendientes":%s,
                 "condicionesPendientes":%s,"verificaciones":[{"descripcion":"Prueba","resultado":"%s"}]}
                """;
        String pendiente = base.formatted(maquina, intervencion, "false", "\"Ajuste pendiente\"", "NO_CONFORME");
        String idPendiente = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(pendiente))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        String rechazar = "{\"decision\":\"RECHAZADA\",\"motivo\":\"Falla\",\"restriccionesRevisadas\":false}";
        String decision = ruta + "/{id}/decision";
        mvc.perform(post(decision, idPendiente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(rechazar)).andExpect(status().isOk());
        mvc.perform(post(decision, idPendiente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(rechazar)).andExpect(status().isOk());
        String historial = "/api/v1/maquinas/" + maquina + "/disponibilidad-retorno/historial";
        mvc.perform(get(historial).with(produccion)).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2)).andExpect(jsonPath("$.content[0].evento").value("RETORNO_RECHAZADO"));
        mvc.perform(get(historial).with(ajeno)).andExpect(status().isNotFound());
        String conforme = base.formatted(maquina, intervencion, "true", "null", "CONFORME");
        String evaluacion = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(conforme))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        String aprobar = "{\"decision\":\"APROBADA\",\"restriccionesRevisadas\":true}";
        jdbc.execute("""
                ALTER TABLE historial_disponibilidad_retorno ADD CONSTRAINT prueba_fallo_disponibilidad
                CHECK (evaluacion_id <> '%s'::uuid OR evento <> 'RETORNO_APROBADO') NOT VALID
                """.formatted(evaluacion));
        try {
            mvc.perform(post(decision, evaluacion).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isBadRequest());
            assertThat(jdbc.queryForObject("SELECT decision FROM retornos_servicio WHERE id = ?", String.class, UUID.fromString(evaluacion))).isNull();
        } finally { jdbc.execute("ALTER TABLE historial_disponibilidad_retorno DROP CONSTRAINT prueba_fallo_disponibilidad"); }
        mvc.perform(post(decision, evaluacion).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isOk());
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("DISPONIBLE");
        mvc.perform(get(historial).with(produccion)).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(4)).andExpect(jsonPath("$.content[0].evento").value("RETORNO_APROBADO"));
        UUID suspension = UUID.randomUUID();
        jdbc.update("INSERT INTO suspensiones_actividad (id, area_id, inicio) VALUES (?, ?, now())", suspension, UUID.fromString(area));
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        jdbc.update("UPDATE suspensiones_actividad SET reanudado_en = now(), reanudado_por = ? WHERE id = ?", UUID.fromString(responsableId), suspension);
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        String evalConParada = altaComo("retornos-servicio/evaluaciones", conforme, tecnico).path("id").asText();
        var paradaActiva = altaComo("paradas", """
                {"maquinaId":"%s","lineaId":"%s","inicio":"%s","descripcion":"Parada después de la evaluación"}
                """.formatted(maquina, linea, Instant.now()), produccion).path("id").asText();
        mvc.perform(post(decision, evalConParada).with(responsable).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(aprobar))
                .andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("APROBADA"));
        mvc.perform(get(historial).with(produccion)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].evaluacionId").value(evalConParada))
                .andExpect(jsonPath("$.content[0].evento").value("RETORNO_APROBADO"))
                .andExpect(jsonPath("$.content[0].estado").value("NO_DISPONIBLE"))
                .andExpect(jsonPath("$.content[0].motivo").value("PARADA"));
        JsonNode duranteParada = disponibilidadDe(maquina, produccion);
        assertThat(duranteParada.path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        assertThat(duranteParada.path("motivo").asText()).isEqualTo("PARADA");
        jdbc.update("UPDATE paradas SET fin = now() WHERE id = ?", UUID.fromString(paradaActiva));
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");

        String reevaluacion = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(conforme))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post(decision, reevaluacion).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isOk());
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("DISPONIBLE");
        mvc.perform(get(historial).with(produccion)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].estado").value("DISPONIBLE"))
                .andExpect(jsonPath("$.content[2].evaluacionId").value(evalConParada))
                .andExpect(jsonPath("$.content[2].estado").value("NO_DISPONIBLE"));
        UUID parada = UUID.randomUUID();
        jdbc.update("INSERT INTO paradas (id, maquina_id, inicio, descripcion) VALUES (?, ?, now(), 'Parada posterior')", parada, UUID.fromString(maquina));
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        jdbc.update("UPDATE paradas SET fin = now() WHERE id = ?", parada);
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        String nueva = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(conforme))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post(decision, nueva).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isOk());
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("DISPONIBLE");
        UUID segunda = UUID.randomUUID();
        jdbc.update("INSERT INTO intervenciones (id, maquina_id, estado, verificacion, resultado) VALUES (?, ?, 'ASIGNADA', 'Revisado', 'Reparado')", segunda, UUID.fromString(maquina));
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        jdbc.update("UPDATE intervenciones SET estado = 'COMPLETADA' WHERE id = ?", segunda);
        jdbc.update("""
                INSERT INTO trabajos_intervencion (id, intervencion_id, clave_operacion, diagnostico, actividades, responsable_id, registrado_en)
                VALUES (?, ?, ?, 'Falla', 'Reparación', ?, now())
                """, UUID.randomUUID(), segunda, UUID.randomUUID(), UUID.fromString(responsableId));
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        String otraAprobacion = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(conforme))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post(decision, otraAprobacion).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isOk());
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        String evalSegunda = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(base.formatted(maquina, segunda, "true", "null", "CONFORME")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        String evalPrimera = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(conforme))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post(decision, evalPrimera).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isOk());
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        mvc.perform(post(decision, evalSegunda).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isOk());
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("DISPONIBLE");
        jdbc.update("UPDATE intervenciones SET estado = 'HISTORICO_DESCONOCIDO' WHERE id = ?", segunda);
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        jdbc.update("UPDATE intervenciones SET estado = 'COMPLETADA' WHERE id = ?", segunda);
        jdbc.update("UPDATE maquinas SET activo = false WHERE id = ?", UUID.fromString(maquina));
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        jdbc.update("UPDATE maquinas SET activo = NULL WHERE id = ?", UUID.fromString(maquina));
        assertThat(disponibilidadDe(maquina, produccion).path("estado").asText()).isEqualTo("NO_DISPONIBLE");
        jdbc.update("UPDATE maquinas SET activo = true WHERE id = ?", UUID.fromString(maquina));
        UUID ordenAjena = UUID.randomUUID();
        UUID paradaAjena = UUID.randomUUID();
        UUID solicitudAjena = UUID.randomUUID();
        jdbc.update("INSERT INTO ordenes_produccion (id, area_id) VALUES (?, ?)", ordenAjena, UUID.fromString(areaAjena));
        jdbc.update("INSERT INTO paradas (id, maquina_id, orden_id, descripcion) VALUES (?, ?, ?, 'Ajena')", paradaAjena, UUID.fromString(maquina), ordenAjena);
        jdbc.update("INSERT INTO solicitudes_mantenimiento (id, maquina_id, parada_id) VALUES (?, ?, ?)", solicitudAjena, UUID.fromString(maquina), paradaAjena);
        jdbc.update("UPDATE intervenciones SET solicitud_id = ? WHERE id = ?", solicitudAjena, intervencion);
        String historialFiltrado = mvc.perform(get(historial).param("size", "100").with(produccion)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(StreamSupport.stream(jsonMapper.readTree(historialFiltrado).path("content").spliterator(), false)
                .map(e -> e.path("evaluacionId").asText()).toList()).doesNotContain(idPendiente, evaluacion, evalConParada, reevaluacion, nueva, otraAprobacion, evalPrimera);
        assertThat(jdbc.queryForObject("SELECT activo FROM maquinas WHERE id = ?", Boolean.class, UUID.fromString(maquina))).isTrue();
        mvc.perform(get("/api/v1/maquinas/disponibilidad-retorno").with(ajeno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(get("/api/v1/maquinas/disponibilidad-retorno")).andExpect(status().isUnauthorized());
    }

	@Test
    void decideRetornoSoloConEvaluacionVigenteYResponsableAutorizado() throws Exception {
        String area = altaArea("Área decisión retorno");
        String otraArea = altaArea("Área ajena decisión");
        String identidad = "decision-responsable-" + UUID.randomUUID();
        String usuario = altaUsuario(identidad, area, true);
        asignarRol(usuario, "RESPONSABLE_MANTENIMIENTO");
        var responsable = user(identidad);
        var tecnico = usuarioDeArea("decision-tecnico-" + UUID.randomUUID(), area, "MANTENIMIENTO");
        var ajeno = usuarioDeArea("decision-ajeno-" + UUID.randomUUID(), otraArea, "RESPONSABLE_MANTENIMIENTO");
        String linea = altaComo("lineas", """
                {"nombre":"Línea decisión","areaId":"%s","activo":true}
                """.formatted(area), responsable).path("id").asText();
        String maquina = altaComo("maquinas", """
                {"codigo":"%s","nombre":"Equipo decisión","lineaId":"%s","activo":true}
                """.formatted("DEC-" + UUID.randomUUID(), linea), responsable).path("id").asText();
        UUID intervencion = UUID.randomUUID();
        jdbc.update("INSERT INTO intervenciones (id, maquina_id, estado, verificacion, resultado) VALUES (?, ?, 'COMPLETADA', 'Revisado', 'Reparado')", intervencion, UUID.fromString(maquina));
        jdbc.update("""
                INSERT INTO trabajos_intervencion (id, intervencion_id, clave_operacion, diagnostico, actividades, responsable_id, registrado_en)
                VALUES (?, ?, ?, 'Falla', 'Reparación', ?, now())
                """, UUID.randomUUID(), intervencion, UUID.randomUUID(), UUID.fromString(usuario));
        String ruta = "/api/v1/retornos-servicio/evaluaciones";
        String base = """
                {"maquinaId":"%s","intervencionId":"%s","sinCondicionesPendientes":%s,
                 "condicionesPendientes":%s,"verificaciones":[{"descripcion":"Prueba","resultado":"%s"}]}
                """;
        String pendiente = base.formatted(maquina, intervencion, "false", "\"Ajuste pendiente\"", "NO_CONFORME");
        String idPendiente = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(pendiente))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        String aprobar = "{\"decision\":\"APROBADA\",\"restriccionesRevisadas\":true}";
        String rechazar = "{\"decision\":\"RECHAZADA\",\"motivo\":\"Hay una falla\",\"restriccionesRevisadas\":false}";
        String rutaDecision = ruta + "/{id}/decision";
        mvc.perform(post(rutaDecision, idPendiente).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isForbidden());
        mvc.perform(post(rutaDecision, idPendiente).with(ajeno).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isNotFound());
        mvc.perform(post(rutaDecision, idPendiente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isConflict());
        mvc.perform(post(rutaDecision, idPendiente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(rechazar.replace("Hay una falla", " "))).andExpect(status().isBadRequest());
        String primera = mvc.perform(post(rutaDecision, idPendiente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(rechazar))
                .andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("RECHAZADA"))
                .andExpect(jsonPath("$.responsableId").value(usuario)).andExpect(jsonPath("$.decididoEn").exists()).andReturn().getResponse().getContentAsString();
        mvc.perform(post(rutaDecision, idPendiente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(rechazar))
                .andExpect(status().isOk()).andExpect(jsonPath("$.decididoEn").value(jsonMapper.readTree(primera).path("decididoEn").asText()));
        mvc.perform(post(rutaDecision, idPendiente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isConflict());
        mvc.perform(get(ruta + "/{id}", idPendiente).with(tecnico)).andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("RECHAZADA")).andExpect(jsonPath("$.motivo").value("Hay una falla"));
        String conforme = base.formatted(maquina, intervencion, "true", "null", "CONFORME");
        String obsoleta = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(conforme))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        String vigente = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(conforme))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        jdbc.update("UPDATE retornos_servicio SET registrado_en = ? WHERE id IN (?, ?)",
                Timestamp.from(Instant.parse("2027-01-01T00:00:00Z")), UUID.fromString(obsoleta), UUID.fromString(vigente));
        mvc.perform(post(rutaDecision, obsoleta).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isConflict());
        mvc.perform(post(rutaDecision, vigente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(aprobar.replace("true", "false"))).andExpect(status().isBadRequest());
        UUID suspension = UUID.randomUUID();
        jdbc.update("INSERT INTO suspensiones_actividad (id, area_id, inicio) VALUES (?, ?, now())", suspension, UUID.fromString(area));
        mvc.perform(post(rutaDecision, vigente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isConflict());
        jdbc.update("UPDATE suspensiones_actividad SET reanudado_en = now() WHERE id = ?", suspension);
        mvc.perform(post(rutaDecision, vigente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isConflict());
        jdbc.update("UPDATE suspensiones_actividad SET reanudado_por = ? WHERE id = ?", UUID.fromString(usuario), suspension);
        UUID suspensionLinea = UUID.randomUUID();
        jdbc.update("INSERT INTO suspensiones_actividad (id, area_id, linea_id, inicio) VALUES (?, ?, ?, now())", suspensionLinea, UUID.fromString(area), UUID.fromString(linea));
        mvc.perform(post(rutaDecision, vigente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isConflict());
        jdbc.update("UPDATE suspensiones_actividad SET reanudado_en = now(), reanudado_por = ? WHERE id = ?", UUID.fromString(usuario), suspensionLinea);
        UUID orden = UUID.randomUUID();
        UUID operacion = UUID.randomUUID();
        UUID suspensionOperacion = UUID.randomUUID();
        jdbc.update("INSERT INTO ordenes_produccion (id, area_id, linea_id) VALUES (?, ?, ?)", orden, UUID.fromString(area), UUID.fromString(linea));
        jdbc.update("INSERT INTO operaciones_orden (id, orden_id) VALUES (?, ?)", operacion, orden);
        jdbc.update("INSERT INTO suspensiones_actividad (id, area_id, operacion_orden_id, inicio) VALUES (?, ?, ?, now())", suspensionOperacion, UUID.fromString(area), operacion);
        mvc.perform(post(rutaDecision, vigente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isConflict());
        jdbc.update("UPDATE suspensiones_actividad SET reanudado_en = now(), reanudado_por = ? WHERE id = ?", UUID.fromString(usuario), suspensionOperacion);
        jdbc.execute("""
                ALTER TABLE retornos_servicio ADD CONSTRAINT prueba_fallo_decision CHECK (id <> '%s'::uuid OR decision <> 'APROBADA') NOT VALID
                """.formatted(vigente));
        try {
            mvc.perform(post(rutaDecision, vigente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar)).andExpect(status().isBadRequest());
            assertThat(jdbc.queryForObject("SELECT decision FROM retornos_servicio WHERE id = ?", String.class, UUID.fromString(vigente))).isNull();
        } finally { jdbc.execute("ALTER TABLE retornos_servicio DROP CONSTRAINT prueba_fallo_decision"); }
        mvc.perform(post(rutaDecision, vigente).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(aprobar))
                .andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("APROBADA"))
                .andExpect(jsonPath("$.responsableId").value(usuario));
        assertThat(jdbc.queryForObject("SELECT activo FROM maquinas WHERE id = ?", Boolean.class, UUID.fromString(maquina))).isTrue();
        assertThat(jdbc.queryForObject("SELECT estado FROM intervenciones WHERE id = ?", String.class, intervencion)).isEqualTo("COMPLETADA");
        assertThat(jdbc.queryForObject("SELECT decision FROM retornos_servicio WHERE id = ?", String.class, UUID.fromString(idPendiente))).isEqualTo("RECHAZADA");
        String simultanea = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(conforme))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        CyclicBarrier inicio = new CyclicBarrier(2);
        try (var ejecutor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> aprobarConcurrente = () -> {
                inicio.await(10, TimeUnit.SECONDS);
                return mvc.perform(post(rutaDecision, simultanea).with(responsable).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(aprobar)).andReturn().getResponse().getStatus();
            };
            java.util.concurrent.Callable<Integer> rechazarConcurrente = () -> {
                inicio.await(10, TimeUnit.SECONDS);
                return mvc.perform(post(rutaDecision, simultanea).with(responsable).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(rechazar)).andReturn().getResponse().getStatus();
            };
            var primero = ejecutor.submit(aprobarConcurrente);
            var segundo = ejecutor.submit(rechazarConcurrente);
            assertThat(new int[]{primero.get(20, TimeUnit.SECONDS), segundo.get(20, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(200, 409);
        }
        String evaluacionCarrera = jsonMapper.readTree(mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(conforme))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asText();
        var seguridad = usuarioDeArea("decision-seguridad-" + UUID.randomUUID(), area, "SEGURIDAD_INDUSTRIAL");
        String reporte = altaComo("reportes-seguridad", reporteEn(area), tecnico).path("id").asText();
        String cuerpoSuspension = """
                {"areaId":"%s","motivo":"Revisión de seguridad"}
                """.formatted(area);
        CyclicBarrier carrera = new CyclicBarrier(2);
        try (var ejecutor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> aprobarAhora = () -> {
                carrera.await(10, TimeUnit.SECONDS);
                return mvc.perform(post(rutaDecision, evaluacionCarrera).with(responsable).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(aprobar)).andReturn();
            };
            java.util.concurrent.Callable<org.springframework.test.web.servlet.MvcResult> suspenderAhora = () -> {
                carrera.await(10, TimeUnit.SECONDS);
                return mvc.perform(post("/api/v1/reportes-seguridad/{id}/suspensiones", reporte).with(seguridad).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpoSuspension)).andReturn();
            };
            var decisionFutura = ejecutor.submit(aprobarAhora);
            var suspensionFutura = ejecutor.submit(suspenderAhora);
            var decisionRespuesta = decisionFutura.get(20, TimeUnit.SECONDS).getResponse();
            var suspensionRespuesta = suspensionFutura.get(20, TimeUnit.SECONDS).getResponse();
            assertThat(suspensionRespuesta.getStatus()).isEqualTo(201);
            assertThat(decisionRespuesta.getStatus()).isIn(200, 409);
            if (decisionRespuesta.getStatus() == 200) {
                Instant decidido = Instant.parse(jsonMapper.readTree(decisionRespuesta.getContentAsString()).path("decididoEn").asText());
                Instant iniciado = Instant.parse(jsonMapper.readTree(suspensionRespuesta.getContentAsString()).path("inicio").asText());
                assertThat(decidido).isBeforeOrEqualTo(iniciado);
            }
        }
    }

	@Test
    void registraVerificacionesDeRetornoSinAutorizarYConAlcance() throws Exception {
        String area = altaArea("Área de retorno");
        String otraArea = altaArea("Área ajena de retorno");
        String identidad = "retorno-tecnico-" + UUID.randomUUID();
        String usuario = altaUsuario(identidad, area, true);
        asignarRol(usuario, "MANTENIMIENTO");
        var tecnico = user(identidad);
        var responsable = usuarioDeArea("retorno-responsable-" + UUID.randomUUID(), area, "RESPONSABLE_MANTENIMIENTO");
        var ajeno = usuarioDeArea("retorno-ajeno-" + UUID.randomUUID(), otraArea, "MANTENIMIENTO");
        var sinRol = usuarioDeArea("retorno-sin-rol-" + UUID.randomUUID(), area, "OPERACION");
        String linea = altaComo("lineas", """
                {"nombre":"Línea retorno","areaId":"%s","activo":true}
                """.formatted(area), responsable).path("id").asText();
        String maquina = altaComo("maquinas", """
                {"codigo":"%s","nombre":"Equipo retorno","lineaId":"%s","activo":true}
                """.formatted("RET-" + UUID.randomUUID(), linea), responsable).path("id").asText();
        String solicitud = altaComo("solicitudes-mantenimiento", """
                {"maquinaId":"%s","descripcion":"Falla"}
                """.formatted(maquina), tecnico).path("id").asText();
        UUID persona = UUID.randomUUID();
        jdbc.update("INSERT INTO personas (id, nombre, area_id, activo) VALUES (?, ?, ?, true)", persona, "Técnico retorno", UUID.fromString(area));
        String intervencion = altaComo("intervenciones", """
                {"maquinaId":"%s","solicitudId":"%s","tecnicoId":"%s","prioridad":"ALTA","fechaObjetivo":"2027-01-15T10:00:00Z"}
                """.formatted(maquina, solicitud, persona), tecnico).path("id").asText();
        String ruta = "/api/v1/retornos-servicio/evaluaciones";
        String cuerpo = """
                {"maquinaId":"%s","intervencionId":"%s","sinCondicionesPendientes":false,
                 "condicionesPendientes":"  Verificar repuesto  ","verificaciones":[
                   {"descripcion":" Inspección visual ","resultado":"CONFORME"},
                   {"descripcion":"Revisión complementaria","resultado":"NO_APLICA","justificacion":" No corresponde "}]}
                """.formatted(maquina, intervencion);
        mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/intervenciones/{id}/trabajos", intervencion).with(tecnico).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"claveOperacion":"%s","diagnostico":"Falla","actividades":"Reparación","repuestos":[]}
                        """.formatted(UUID.randomUUID()))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/intervenciones/{id}/completar", intervencion).with(tecnico).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"verificacion":"Prueba de funcionamiento","resultado":"Reparado"}
                        """)).andExpect(status().isOk());
        mvc.perform(post(ruta).with(sinRol).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isForbidden());
        mvc.perform(post(ruta).with(ajeno).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isNotFound());
        mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo.replace(maquina, UUID.randomUUID().toString()))).andExpect(status().isBadRequest());
        mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo.replace("  Verificar repuesto  ", "  "))).andExpect(status().isBadRequest());
        mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo.replace(" No corresponde ", "  "))).andExpect(status().isBadRequest());
        mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo.replace("CONFORME", "INVENTADO"))).andExpect(status().isBadRequest());
        mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo.replace("\"maquinaId\":", "\"decision\":\"APROBADA\",\"maquinaId\":"))).andExpect(status().isBadRequest());
        jdbc.execute("ALTER TABLE verificaciones_retorno_servicio ADD CONSTRAINT prueba_fallo_retorno CHECK (descripcion <> 'Inspección visual') NOT VALID");
        try {
            mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isBadRequest());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM retornos_servicio WHERE intervencion_id = ?", Long.class,
                    UUID.fromString(intervencion))).isZero();
        } finally {
            jdbc.execute("ALTER TABLE verificaciones_retorno_servicio DROP CONSTRAINT prueba_fallo_retorno");
        }
        String respuesta = mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.registradoPor").value(usuario))
                .andExpect(jsonPath("$.registradoEn").exists()).andExpect(jsonPath("$.condicionesPendientes").value("Verificar repuesto"))
                .andExpect(jsonPath("$.verificaciones.length()").value(2))
                .andExpect(jsonPath("$.verificaciones[0].registradoPor").value(usuario)).andReturn().getResponse().getContentAsString();
        String id = jsonMapper.readTree(respuesta).path("id").asText();
        mvc.perform(get(ruta + "/{id}", id).with(responsable)).andExpect(status().isOk())
                .andExpect(jsonPath("$.verificaciones.length()").value(2));
        mvc.perform(get(ruta + "/{id}", id).with(ajeno)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT decision FROM retornos_servicio WHERE id = ?", String.class, UUID.fromString(id))).isNull();
        assertThat(jdbc.queryForObject("SELECT estado FROM intervenciones WHERE id = ?", String.class, UUID.fromString(intervencion))).isEqualTo("COMPLETADA");
        assertThat(jdbc.queryForObject("SELECT activo FROM maquinas WHERE id = ?", Boolean.class, UUID.fromString(maquina))).isTrue();
        mvc.perform(delete("/api/v1/retornos-servicio/{id}", id).with(tecnico).with(csrf())).andExpect(status().isForbidden());
        UUID ordenAjena = UUID.randomUUID();
        jdbc.update("INSERT INTO ordenes_produccion (id, area_id) VALUES (?, ?)", ordenAjena, UUID.fromString(otraArea));
        UUID parada = UUID.randomUUID();
        jdbc.update("INSERT INTO paradas (id, maquina_id, orden_id, descripcion) VALUES (?, ?, ?, ?)",
                parada, UUID.fromString(maquina), ordenAjena, "Parada ajena");
        jdbc.update("UPDATE solicitudes_mantenimiento SET parada_id = ? WHERE id = ?", parada, UUID.fromString(solicitud));
        mvc.perform(get(ruta + "/{id}", id).with(tecnico)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/retornos-servicio/{id}", id).with(tecnico)).andExpect(status().isNotFound());
        mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isNotFound());
        jdbc.update("UPDATE solicitudes_mantenimiento SET parada_id = NULL WHERE id = ?", UUID.fromString(solicitud));
        String sinCondiciones = cuerpo.replace("\"sinCondicionesPendientes\":false", "\"sinCondicionesPendientes\":true")
                .replace("  Verificar repuesto  ", " ");
        mvc.perform(post(ruta).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(sinCondiciones))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.sinCondicionesPendientes").value(true));
    }

	@Test
    void registraYVersionaEstimacionesConAutorYAlcance() throws Exception {
        String area = altaArea("Área estimaciones");
        String ajena = altaArea("Área ajena estimaciones");
        String identidad = "estimacion-" + UUID.randomUUID();
        String actor = altaUsuario(identidad, area, true);
        asignarRol(actor, "MANTENIMIENTO");
        var mantenimiento = user(identidad);
        var externo = usuarioDeArea("estimacion-externo-" + UUID.randomUUID(), ajena, "MANTENIMIENTO");
        var sinRol = usuarioDeArea("estimacion-personal-" + UUID.randomUUID(), area, "PERSONAL");
        var responsable = usuarioDeArea("estimacion-responsable-" + UUID.randomUUID(), area, "RESPONSABLE_MANTENIMIENTO");
        String linea = altaComo("lineas", """
                {"nombre":"Línea estimación","areaId":"%s","activo":true}
                """.formatted(area), responsable).path("id").asText();
        String maquina = altaComo("maquinas", """
                {"codigo":"%s","nombre":"Equipo","lineaId":"%s","activo":true}
                """.formatted("EST-" + UUID.randomUUID(), linea), responsable).path("id").asText();
        String solicitud = altaComo("solicitudes-mantenimiento", """
                {"maquinaId":"%s","descripcion":"Falla"}
                """.formatted(maquina), mantenimiento).path("id").asText();
        UUID persona = UUID.randomUUID();
        jdbc.update("INSERT INTO personas (id, nombre, area_id, activo) VALUES (?, ?, ?, true)", persona, "Técnico", UUID.fromString(area));
        String intervencion = altaComo("intervenciones", """
                {"maquinaId":"%s","solicitudId":"%s","tecnicoId":"%s","prioridad":"ALTA","fechaObjetivo":"2027-01-15T10:00:00Z"}
                """.formatted(maquina, solicitud, persona), mantenimiento).path("id").asText();
        String ruta = "/api/v1/estimaciones-reparacion";
        String datos = """
                {"intervencionId":"%s","finalizacionEstimada":"2027-01-15T14:30:00-04:00"}
                """.formatted(intervencion);
        mvc.perform(post(ruta).with(sinRol).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos)).andExpect(status().isForbidden());
        mvc.perform(post(ruta).with(externo).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos)).andExpect(status().isNotFound());
        mvc.perform(post(ruta).with(mantenimiento).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(datos.replace("}", ",\"autorId\":\"" + UUID.randomUUID() + "\"}"))).andExpect(status().isBadRequest());
        String inicialJson = mvc.perform(post(ruta).with(mantenimiento).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.autorId").value(actor))
                .andExpect(jsonPath("$.registradaEn").exists()).andExpect(jsonPath("$.revision").isNumber())
                .andReturn().getResponse().getContentAsString();
        JsonNode inicial = jsonMapper.readTree(inicialJson);
        String idInicial = inicial.path("id").asText();
        mvc.perform(post(ruta).with(mantenimiento).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos)).andExpect(status().isConflict());
        String cambio = """
                {"finalizacionEstimada":"2027-01-16T18:30:00Z","motivo":"  Falta un repuesto  "}
                """;
        mvc.perform(put(ruta + "/{id}", idInicial).with(mantenimiento).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.replace("  Falta un repuesto  ", "   "))).andExpect(status().isBadRequest());
        mvc.perform(put(ruta + "/{id}", idInicial).with(externo).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cambio)).andExpect(status().isNotFound());
        String nuevaJson = mvc.perform(put(ruta + "/{id}", idInicial).with(mantenimiento).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cambio))
                .andExpect(status().isOk()).andExpect(jsonPath("$.motivo").value("Falta un repuesto"))
                .andExpect(jsonPath("$.autorId").value(actor)).andReturn().getResponse().getContentAsString();
        JsonNode nueva = jsonMapper.readTree(nuevaJson);
        assertThat(nueva.path("id").asText()).isNotEqualTo(idInicial);
        assertThat(nueva.path("revision").asLong()).isGreaterThan(inicial.path("revision").asLong());
        mvc.perform(put(ruta + "/{id}", idInicial).with(mantenimiento).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cambio)).andExpect(status().isConflict());
        mvc.perform(get(ruta + "/{id}", idInicial).with(mantenimiento)).andExpect(status().isOk())
                .andExpect(jsonPath("$.finalizacionEstimada").value("2027-01-15T18:30:00Z"));
        mvc.perform(get(ruta).param("intervencionId", intervencion).with(mantenimiento)).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(nueva.path("id").asText()));
        mvc.perform(get(ruta).with(externo)).andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(delete(ruta + "/{id}", idInicial).with(mantenimiento).with(csrf())).andExpect(status().isMethodNotAllowed());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM estimaciones_reparacion WHERE intervencion_id = ?", Long.class,
                UUID.fromString(intervencion))).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT estado FROM intervenciones WHERE id = ?", String.class,
                UUID.fromString(intervencion))).isEqualTo("ASIGNADA");
        CyclicBarrier inicio = new CyclicBarrier(2);
        String revisionActual = nueva.path("id").asText();
        String simultaneo = cambio.replace("2027-01-16", "2027-01-17");
        try (var ejecutor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> actualizar = () -> {
                inicio.await(10, TimeUnit.SECONDS);
                return mvc.perform(put(ruta + "/{id}", revisionActual).with(mantenimiento).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(simultaneo)).andReturn().getResponse().getStatus();
            };
            var primero = ejecutor.submit(actualizar);
            var segundo = ejecutor.submit(actualizar);
            assertThat(new int[]{primero.get(20, TimeUnit.SECONDS), segundo.get(20, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(200, 409);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM estimaciones_reparacion WHERE intervencion_id = ?", Long.class,
                UUID.fromString(intervencion))).isEqualTo(3);
        UUID ordenAjena = UUID.randomUUID();
        jdbc.update("INSERT INTO ordenes_produccion (id, area_id) VALUES (?, ?)", ordenAjena, UUID.fromString(ajena));
        UUID paradaAjena = UUID.randomUUID();
        jdbc.update("INSERT INTO paradas (id, maquina_id, orden_id, descripcion) VALUES (?, ?, ?, ?)",
                paradaAjena, UUID.fromString(maquina), ordenAjena, "Parada de otra área");
        jdbc.update("UPDATE solicitudes_mantenimiento SET parada_id = ? WHERE id = ?", paradaAjena, UUID.fromString(solicitud));
        mvc.perform(get(ruta + "/{id}", idInicial).with(mantenimiento)).andExpect(status().isNotFound());
        mvc.perform(get(ruta).param("intervencionId", intervencion).with(mantenimiento))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(put(ruta + "/{id}", revisionActual).with(mantenimiento).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(simultaneo)).andExpect(status().isNotFound());
    }

	@Test
	void registraTrabajoYRepuestosConAlcanceIdempotenciaYReversion() throws Exception {
		String area = altaArea("Área de trabajo de intervención");
		String ajena = altaArea("Área ajena de trabajo");
		var responsable = usuarioDeArea("trabajo-resp-" + UUID.randomUUID(), area, "RESPONSABLE_MANTENIMIENTO");
		String identidad = "trabajo-tecnico-" + UUID.randomUUID();
		String cuenta = altaUsuario(identidad, area, true);
		asignarRol(cuenta, "MANTENIMIENTO");
		var tecnico = user(identidad);
		var otro = usuarioDeArea("trabajo-ajeno-" + UUID.randomUUID(), ajena, "MANTENIMIENTO");
		var sinRol = usuarioDeArea("trabajo-personal-" + UUID.randomUUID(), area, "PERSONAL");
		String linea = altaComo("lineas", """
				{"nombre":"Línea trabajo","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo","lineaId":"%s","activo":true}
				""".formatted("TRA-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		String solicitud = altaComo("solicitudes-mantenimiento", """
				{"maquinaId":"%s","descripcion":"Anomalía"}
				""".formatted(maquina), tecnico).path("id").asText();
		UUID persona = UUID.randomUUID();
		jdbc.update("INSERT INTO personas (id, nombre, area_id, activo) VALUES (?, ?, ?, true)",
				persona, "Técnica", UUID.fromString(area));
		String intervencion = altaComo("intervenciones", """
				{"maquinaId":"%s","solicitudId":"%s","tecnicoId":"%s","prioridad":"ALTA","fechaObjetivo":"2026-12-20T10:00:00Z"}
				""".formatted(maquina, solicitud, persona), tecnico).path("id").asText();
		String rutaEstado = "/api/v1/intervenciones/" + intervencion + "/";
		String completar = "{\"verificacion\":\"Prueba de funcionamiento\",\"resultado\":\"Correcto\"}";
		mvc.perform(post(rutaEstado + "completar").with(tecnico).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(completar)).andExpect(status().isConflict());
		String articulo = alta("articulos", """
				{"codigo":"%s","nombre":"Rodamiento","categoria":"Repuesto","unidad":"unidad","activo":true,"requiereLote":true}
				""".formatted("REP-" + UUID.randomUUID())).path("id").asText();
		UUID almacen = UUID.randomUUID(), otroAlmacen = UUID.randomUUID();
		UUID lote = UUID.randomUUID(), otroLote = UUID.randomUUID();
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true), (?, true)", almacen, otroAlmacen);
		jdbc.update("INSERT INTO lotes (id, articulo_id) VALUES (?, ?), (?, ?)",
				lote, UUID.fromString(articulo), otroLote, UUID.fromString(articulo));
		alta("movimientos-inventario", datosMovimiento("ENTRADA", UUID.fromString(articulo), almacen, lote, 3, UUID.randomUUID()));
		alta("movimientos-inventario", datosMovimiento("ENTRADA", UUID.fromString(articulo), otroAlmacen, otroLote, 9, UUID.randomUUID()));
		String clave = UUID.randomUUID().toString();
		String datos = """
				{"claveOperacion":"%s","diagnostico":"  Desgaste  ","actividades":" Cambio de pieza ",
				"repuestos":[{"articuloId":"%s","almacenId":"%s","loteId":"%s","cantidad":2}]}
				""".formatted(clave, articulo, almacen, lote);
		String ruta = "/api/v1/intervenciones/" + intervencion + "/trabajos";
		mvc.perform(post(ruta).with(sinRol).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isForbidden());
		mvc.perform(post(ruta).with(otro).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isNotFound());
		mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.replace("\"cantidad\":2", "\"cantidad\":0"))).andExpect(status().isBadRequest());
		mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.replace(articulo, UUID.randomUUID().toString()))).andExpect(status().isNotFound());
		mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.replace("\"cantidad\":2", "\"cantidad\":4"))).andExpect(status().isConflict());
		mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.replace(lote.toString(), otroLote.toString()))).andExpect(status().isConflict());
		jdbc.execute("ALTER TABLE repuestos_trabajo_intervencion ADD CONSTRAINT prueba_rechazar_repuesto CHECK (cantidad <> 2) NOT VALID");
		try {
			mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
					.andExpect(status().isBadRequest());
			assertThat(jdbc.queryForObject("SELECT count(*) FROM trabajos_intervencion WHERE intervencion_id = ?", Long.class,
					UUID.fromString(intervencion))).isZero();
			assertThat(jdbc.queryForObject("SELECT estado FROM intervenciones WHERE id = ?", String.class,
					UUID.fromString(intervencion))).isEqualTo("ASIGNADA");
			assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE intervencion_id = ?",
					Long.class, UUID.fromString(intervencion))).isZero();
		} finally {
			jdbc.execute("ALTER TABLE repuestos_trabajo_intervencion DROP CONSTRAINT prueba_rechazar_repuesto");
		}
		String respuesta = mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isOk()).andExpect(jsonPath("$.diagnostico").value("Desgaste"))
				.andExpect(jsonPath("$.responsableId").value(cuenta))
				.andExpect(jsonPath("$.repuestos[0].unidad").value("unidad"))
				.andExpect(jsonPath("$.repuestos[0].almacenId").value(almacen.toString()))
				.andExpect(jsonPath("$.repuestos[0].loteId").value(lote.toString()))
				.andExpect(jsonPath("$.repuestos[0].movimientoId").isNotEmpty())
				.andReturn().getResponse().getContentAsString();
		String trabajo = jsonMapper.readTree(respuesta).path("id").asText();
		mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(trabajo));
		mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.replace("Desgaste", "Otra causa"))).andExpect(status().isConflict());
		mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.replace(almacen.toString(), otroAlmacen.toString()))).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT estado FROM intervenciones WHERE id = ?", String.class,
				UUID.fromString(intervencion))).isEqualTo("EN_CURSO");
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM historial_estados_intervencion WHERE intervencion_id = ?
				AND estado_anterior = 'ASIGNADA' AND estado_nuevo = 'EN_CURSO' AND responsable_id = ?
				""", Long.class, UUID.fromString(intervencion), UUID.fromString(cuenta))).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE intervencion_id = ?", Long.class,
				UUID.fromString(intervencion))).isEqualTo(1L);
		assertThat(jdbc.queryForObject("""
				SELECT cantidad FROM movimientos_inventario
				WHERE id = ? AND tipo = 'SALIDA' AND articulo_id = ? AND almacen_id = ? AND lote_id = ?
				""", java.math.BigDecimal.class,
				UUID.fromString(jsonMapper.readTree(respuesta).path("repuestos").get(0).path("movimientoId").asText()),
				UUID.fromString(articulo), almacen, lote)).isEqualByComparingTo("2");
        String segundoDatos = """
                {"claveOperacion":"%s","diagnostico":"Desgaste","actividades":"Cambio de pieza","repuestos":[]}
                """.formatted(UUID.randomUUID());
        String segundoRespuesta = mvc.perform(post(ruta).with(tecnico).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(segundoDatos)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String segundoTrabajo = jsonMapper.readTree(segundoRespuesta).path("id").asText();
        String listaRespuesta = mvc.perform(get(ruta).with(tecnico)).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2)).andReturn().getResponse().getContentAsString();
        JsonNode listaTrabajos = jsonMapper.readTree(listaRespuesta).path("content");
        assertThat(StreamSupport.stream(listaTrabajos.spliterator(), false)
                .filter(t -> t.path("id").asText().equals(trabajo)).findFirst().orElseThrow().path("repuestos").size()).isEqualTo(1);
        assertThat(StreamSupport.stream(listaTrabajos.spliterator(), false)
                .filter(t -> t.path("id").asText().equals(segundoTrabajo)).findFirst().orElseThrow().path("repuestos").size()).isZero();
		String legado = """
				{"claveOperacion":"%s","diagnostico":"Legado","actividades":"Cambio anterior",
				"repuestos":[{"articuloId":"%s","cantidad":2}]}
				""".formatted(UUID.randomUUID(), articulo);
		mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(legado))
				.andExpect(status().isBadRequest());
		UUID trabajoLegado = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO trabajos_intervencion
				    (id, intervencion_id, clave_operacion, diagnostico, actividades, responsable_id, registrado_en)
				VALUES (?, ?, ?, 'Legado', 'Cambio anterior', ?, now())
				""", trabajoLegado, UUID.fromString(intervencion),
				UUID.fromString(jsonMapper.readTree(legado).path("claveOperacion").asText()), UUID.fromString(cuenta));
		jdbc.update("""
				INSERT INTO repuestos_trabajo_intervencion (id, trabajo_id, articulo_id, cantidad, unidad)
				VALUES (?, ?, ?, 2, 'unidad')
				""", UUID.randomUUID(), trabajoLegado, UUID.fromString(articulo));
		mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(legado))
				.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(trabajoLegado.toString()))
				.andExpect(jsonPath("$.repuestos[0].movimientoId").isEmpty());
		mvc.perform(post(ruta).with(tecnico).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(legado.replace("\"cantidad\":2", "\"cantidad\":3"))).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE intervencion_id = ?",
				Long.class, UUID.fromString(intervencion))).isEqualTo(1L);
		mvc.perform(get(ruta).with(otro)).andExpect(status().isNotFound());
		mvc.perform(post(rutaEstado + "completar").with(sinRol).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(completar)).andExpect(status().isForbidden());
		mvc.perform(post(rutaEstado + "completar").with(otro).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(completar)).andExpect(status().isNotFound());
		mvc.perform(post(rutaEstado + "completar").with(tecnico).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"verificacion\":\"  \",\"resultado\":\"Correcto\"}"))
				.andExpect(status().isBadRequest());
		mvc.perform(post(rutaEstado + "esperar").with(tecnico).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estadoNuevo").value("EN_ESPERA"));
		mvc.perform(post(rutaEstado + "completar").with(tecnico).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(completar)).andExpect(status().isConflict());
		mvc.perform(post(rutaEstado + "reanudar").with(tecnico).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estadoNuevo").value("EN_CURSO"));
		jdbc.execute("""
				ALTER TABLE historial_estados_intervencion ADD CONSTRAINT prueba_rechazar_completada
				CHECK (estado_nuevo <> 'COMPLETADA' OR intervencion_id <> '%s'::uuid) NOT VALID
				""".formatted(intervencion));
		try {
			mvc.perform(post(rutaEstado + "completar").with(tecnico).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(completar)).andExpect(status().isBadRequest());
			assertThat(jdbc.queryForObject("SELECT estado FROM intervenciones WHERE id = ?", String.class,
					UUID.fromString(intervencion))).isEqualTo("EN_CURSO");
			assertThat(jdbc.queryForObject("SELECT resultado FROM intervenciones WHERE id = ?", String.class,
					UUID.fromString(intervencion))).isNull();
		} finally {
			jdbc.execute("ALTER TABLE historial_estados_intervencion DROP CONSTRAINT prueba_rechazar_completada");
		}
		mvc.perform(post(rutaEstado + "completar").with(tecnico).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(completar))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estadoAnterior").value("EN_CURSO"))
				.andExpect(jsonPath("$.estadoNuevo").value("COMPLETADA"))
				.andExpect(jsonPath("$.resultado").value("Correcto"))
				.andExpect(jsonPath("$.responsableId").value(cuenta));
		mvc.perform(post(rutaEstado + "completar").with(tecnico).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(completar)).andExpect(status().isConflict());
		mvc.perform(put("/api/v1/intervenciones/{id}", intervencion).with(tecnico).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"tecnicoId":"%s","prioridad":"ALTA","fechaObjetivo":"2026-12-20T10:00:00Z"}
                        """.formatted(persona))).andExpect(status().isConflict());
		mvc.perform(get(rutaEstado + "historial-estados").with(tecnico))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(6));
		mvc.perform(get(rutaEstado + "historial-estados").with(otro)).andExpect(status().isNotFound());
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM historial_estados_intervencion WHERE intervencion_id = ?
				AND estado_nuevo IN ('EN_ESPERA', 'EN_CURSO', 'COMPLETADA')
				AND responsable_id = ? AND cambiado_en IS NOT NULL
				""", Long.class, UUID.fromString(intervencion), UUID.fromString(cuenta))).isEqualTo(4);
		assertThat(jdbc.queryForObject("SELECT activo FROM maquinas WHERE id = ?", Boolean.class,
				UUID.fromString(maquina))).isTrue();
	}

	@Test
	void creaYAsignaIntervencionConHistorialYProtegeLasRelaciones() throws Exception {
		String area = altaArea("Área de asignación de intervención");
		String areaAjena = altaArea("Área ajena de intervención");
		String identidad = "asignador-" + UUID.randomUUID();
		String actor = altaUsuario(identidad, area, true);
		asignarRol(actor, "MANTENIMIENTO");
		var mantenimiento = user(identidad);
		var responsable = usuarioDeArea("responsable-asignacion-" + UUID.randomUUID(), area, "RESPONSABLE_MANTENIMIENTO");
		var ajeno = usuarioDeArea("ajeno-asignacion-" + UUID.randomUUID(), areaAjena, "MANTENIMIENTO");
		var sinRol = usuarioDeArea("personal-asignacion-" + UUID.randomUUID(), area, "PERSONAL");
		String linea = altaComo("lineas", """
				{"nombre":"Línea de intervención","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo","lineaId":"%s","activo":true}
				""".formatted("INT-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		String otraMaquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Otro equipo","lineaId":"%s","activo":true}
				""".formatted("INT-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		UUID tecnico = UUID.randomUUID();
		jdbc.update("INSERT INTO personas (id, nombre, area_id, activo) VALUES (?, ?, ?, true)", tecnico, "Técnica", UUID.fromString(area));
		UUID tecnicoInactivo = UUID.randomUUID();
		jdbc.update("INSERT INTO personas (id, nombre, area_id, activo) VALUES (?, ?, ?, false)", tecnicoInactivo, "Inactivo", UUID.fromString(area));
		UUID tecnicoSinArea = UUID.randomUUID();
		jdbc.update("INSERT INTO personas (id, nombre, activo) VALUES (?, ?, true)", tecnicoSinArea, "Sin área");
		UUID solicitud = UUID.randomUUID();
		jdbc.update("INSERT INTO solicitudes_mantenimiento (id, maquina_id, descripcion) VALUES (?, ?, ?)", solicitud, UUID.fromString(maquina), "Anomalía");
		String datos = """
				{"maquinaId":"%s","solicitudId":"%s","tecnicoId":"%s","prioridad":" Alta ","fechaObjetivo":"2026-12-15T10:00:00Z"}
				""".formatted(maquina, solicitud, tecnico);
        enviarAlta("intervenciones", datos.replace(maquina, UUID.randomUUID().toString()), mantenimiento).andExpect(status().isConflict());
        enviarAlta("intervenciones", datos.replace(solicitud.toString(), UUID.randomUUID().toString()), mantenimiento).andExpect(status().isConflict());
        enviarAlta("intervenciones", datos.replace(tecnico.toString(), UUID.randomUUID().toString()), mantenimiento).andExpect(status().isConflict());
		enviarAlta("intervenciones", datos, ajeno).andExpect(status().isForbidden());
		enviarAlta("intervenciones", datos, sinRol).andExpect(status().isForbidden());
		enviarAlta("intervenciones", datos.replace(tecnico.toString(), tecnicoInactivo.toString()), mantenimiento)
				.andExpect(status().isBadRequest());
		enviarAlta("intervenciones", datos.replace(tecnico.toString(), tecnicoSinArea.toString()), mantenimiento)
				.andExpect(status().isForbidden());
		enviarAlta("intervenciones", datos.replace(maquina, otraMaquina), mantenimiento).andExpect(status().isBadRequest());
		enviarAlta("intervenciones", datos.replace(" Alta ", "  "), mantenimiento).andExpect(status().isBadRequest());
		enviarAlta("intervenciones", datos.replace("\"prioridad\":", "\"estado\":\"COMPLETADA\",\"prioridad\":"), mantenimiento)
				.andExpect(status().isBadRequest());
		JsonNode creada = altaComo("intervenciones", datos, mantenimiento);
		String id = creada.path("id").asText();
		assertThat(creada.path("estado").asText()).isEqualTo("ASIGNADA");
		assertThat(creada.path("prioridad").asText()).isEqualTo("Alta");
		mvc.perform(put("/api/v1/intervenciones/{id}", id).with(mantenimiento).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datos.replace(maquina, otraMaquina)
						.replace("\"prioridad\":", "\"estado\":\"ASIGNADA\",\"prioridad\":")))
				.andExpect(status().isBadRequest());
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM historial_estados_intervencion
				WHERE intervencion_id = ? AND responsable_id = ? AND cambiado_en IS NOT NULL
				AND ((estado_anterior IS NULL AND estado_nuevo = 'PENDIENTE')
				OR (estado_anterior = 'PENDIENTE' AND estado_nuevo = 'ASIGNADA'))
				""", Long.class, UUID.fromString(id), UUID.fromString(actor))).isEqualTo(2);
		mvc.perform(get("/api/v1/intervenciones/{id}/historial-estados", id).with(mantenimiento))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].estadoNuevo").value("ASIGNADA"))
                .andExpect(jsonPath("$.content[1].estadoNuevo").value("PENDIENTE"));
        UUID nuevoTecnico = UUID.randomUUID();
        jdbc.update("INSERT INTO personas (id, nombre, area_id, activo) VALUES (?, ?, ?, true)", nuevoTecnico, "Nuevo técnico", UUID.fromString(area));
        String asignacion = """
                {"tecnicoId":"%s","prioridad":"URGENTE","fechaObjetivo":"2026-12-20T10:00:00Z"}
                """.formatted(nuevoTecnico);
        mvc.perform(put("/api/v1/intervenciones/{id}", id).with(mantenimiento).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(asignacion))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tecnicoId").value(nuevoTecnico.toString()));
        mvc.perform(put("/api/v1/intervenciones/{id}", id).with(mantenimiento).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(asignacion)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria_cambios WHERE registro_id = ? AND accion = 'ACTUALIZAR_ASIGNACION'
                AND usuario_id = ? AND valores_anteriores->>'tecnicoId' = ? AND valores_nuevos->>'tecnicoId' = ?
                """, Long.class, UUID.fromString(id), UUID.fromString(actor), tecnico.toString(), nuevoTecnico.toString())).isEqualTo(1);
        mvc.perform(put("/api/v1/intervenciones/{id}", id).with(mantenimiento).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(asignacion.replace(nuevoTecnico.toString(), UUID.randomUUID().toString())))
                .andExpect(status().isConflict());
        jdbc.execute("""
                ALTER TABLE auditoria_cambios ADD CONSTRAINT prueba_fallo_auditoria_intervencion
                CHECK (registro_id <> '%s'::uuid OR accion <> 'ACTUALIZAR_ASIGNACION') NOT VALID
                """.formatted(id));
        try {
            mvc.perform(put("/api/v1/intervenciones/{id}", id).with(mantenimiento).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(asignacion.replace("URGENTE", "BAJA")))
                    .andExpect(status().isBadRequest());
            assertThat(jdbc.queryForObject("SELECT prioridad FROM intervenciones WHERE id = ?", String.class,
                    UUID.fromString(id))).isEqualTo("URGENTE");
        } finally {
            jdbc.execute("ALTER TABLE auditoria_cambios DROP CONSTRAINT prueba_fallo_auditoria_intervencion");
        }
        mvc.perform(delete("/api/v1/intervenciones/{id}", id).with(mantenimiento).with(csrf()))
                .andExpect(status().isMethodNotAllowed());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM historial_estados_intervencion WHERE intervencion_id = ?", Long.class,
                UUID.fromString(id))).isEqualTo(2);
		Long antes = jdbc.queryForObject("SELECT count(*) FROM intervenciones WHERE solicitud_id = ?", Long.class, solicitud);
		jdbc.execute("""
				ALTER TABLE historial_estados_intervencion ADD CONSTRAINT prueba_fallo_asignacion
				CHECK (responsable_id <> '%s'::uuid OR estado_nuevo <> 'ASIGNADA') NOT VALID
				""".formatted(actor));
		try {
			enviarAlta("intervenciones", datos, mantenimiento).andExpect(status().isBadRequest());
			assertThat(jdbc.queryForObject("SELECT count(*) FROM intervenciones WHERE solicitud_id = ?", Long.class, solicitud))
					.isEqualTo(antes);
		} finally {
			jdbc.execute("ALTER TABLE historial_estados_intervencion DROP CONSTRAINT prueba_fallo_asignacion");
		}
		mvc.perform(put("/api/v1/intervenciones/{id}", id).with(mantenimiento).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(datos.replace("\"prioridad\":", "\"estado\":\"COMPLETADA\",\"prioridad\":")))
				.andExpect(status().isBadRequest());
		assertThat(jdbc.queryForObject("SELECT estado FROM intervenciones WHERE id = ?", String.class, UUID.fromString(id)))
				.isEqualTo("ASIGNADA");
		UUID historia = jdbc.queryForObject("""
				SELECT id FROM historial_estados_intervencion WHERE intervencion_id = ? AND estado_nuevo = 'ASIGNADA'
				""", UUID.class, UUID.fromString(id));
		mvc.perform(get("/api/v1/historial-estados-intervencion/{id}", historia).with(mantenimiento))
				.andExpect(status().isOk());
		UUID tecnicoAjeno = UUID.randomUUID();
		jdbc.update("INSERT INTO personas (id, nombre, area_id, activo) VALUES (?, ?, ?, true)", tecnicoAjeno, "Fuera", UUID.fromString(areaAjena));
		jdbc.update("UPDATE intervenciones SET tecnico_id = ? WHERE id = ?", tecnicoAjeno, UUID.fromString(id));
		mvc.perform(get("/api/v1/historial-estados-intervencion/{id}", historia).with(mantenimiento))
				.andExpect(status().isNotFound());
	}

	@Test
	void bandejaFiltraPendientesPorAreaYReportesPorSolicitante() throws Exception {
		String area = altaArea("Área de bandeja");
		String otraArea = altaArea("Otra área de bandeja");
		var responsable = usuarioDeArea("bandeja-resp-" + UUID.randomUUID(), area, "RESPONSABLE_MANTENIMIENTO");
		var tecnico = usuarioDeArea("bandeja-tec-" + UUID.randomUUID(), area, "MANTENIMIENTO");
		String identidad = "bandeja-autor-" + UUID.randomUUID();
		String autor = altaUsuario(identidad, area, true);
		asignarRol(autor, "OPERACION");
		var operario = user(identidad);
		String identidadOtro = "bandeja-otro-" + UUID.randomUUID();
		String otro = altaUsuario(identidadOtro, area, true);
		asignarRol(otro, "OPERACION");
		var otroOperario = user(identidadOtro);
		var responsableAjeno = usuarioDeArea("bandeja-resp-ajeno-" + UUID.randomUUID(), otraArea, "RESPONSABLE_MANTENIMIENTO");
		String linea = altaComo("lineas", """
				{"nombre":"Línea de bandeja","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo","lineaId":"%s","activo":true}
				""".formatted("BAN-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		String lineaAjena = altaComo("lineas", """
				{"nombre":"Línea ajena","areaId":"%s","activo":true}
				""".formatted(otraArea), responsableAjeno).path("id").asText();
		String maquinaAjena = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo ajeno","lineaId":"%s","activo":true}
				""".formatted("BAN-" + UUID.randomUUID(), lineaAjena), responsableAjeno).path("id").asText();
		String datos = """
				{"maquinaId":"%s","descripcion":"Anomalía"}
				""".formatted(maquina);
		String propia = altaComo("solicitudes-mantenimiento", datos, operario).path("id").asText();
		String otra = altaComo("solicitudes-mantenimiento", datos, otroOperario).path("id").asText();
		String finalizada = altaComo("solicitudes-mantenimiento", datos, operario).path("id").asText();
		UUID fuera = UUID.randomUUID();
		jdbc.update("INSERT INTO solicitudes_mantenimiento (id, maquina_id, solicitante_id, estado, descripcion, creada_en) VALUES (?, ?, ?, ?, ?, now())",
				fuera, UUID.fromString(maquinaAjena), UUID.fromString(autor), "PENDIENTE", "Anomalía");
		String ruta = "/api/v1/solicitudes-mantenimiento/";
		mvc.perform(post(ruta + finalizada + "/atender").with(operario).with(csrf()))
				.andExpect(status().isForbidden());
		mvc.perform(post(ruta + finalizada + "/atender").with(responsableAjeno).with(csrf()))
				.andExpect(status().isForbidden());
		jdbc.execute("""
				ALTER TABLE auditoria_cambios ADD CONSTRAINT prueba_fallo_atender
				CHECK (registro_id <> '%s'::uuid OR accion <> 'ATENDER') NOT VALID
				""".formatted(finalizada));
		try {
			mvc.perform(post(ruta + finalizada + "/atender").with(tecnico).with(csrf()))
					.andExpect(status().isBadRequest());
			assertThat(jdbc.queryForObject("SELECT estado FROM solicitudes_mantenimiento WHERE id = ?", String.class,
					UUID.fromString(finalizada))).isEqualTo("PENDIENTE");
		} finally {
			jdbc.execute("ALTER TABLE auditoria_cambios DROP CONSTRAINT prueba_fallo_atender");
		}
		mvc.perform(post(ruta + finalizada + "/atender").with(tecnico).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("ATENDIDA"));
		mvc.perform(post(ruta + finalizada + "/atender").with(tecnico).with(csrf()))
				.andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM auditoria_cambios WHERE entidad = 'solicitudes_mantenimiento'
				AND registro_id = ? AND accion = 'ATENDER' AND valores_anteriores->>'estado' = 'PENDIENTE'
				AND valores_nuevos->>'estado' = 'ATENDIDA' AND usuario_id IS NOT NULL AND ocurrido_en IS NOT NULL
				""", Long.class, UUID.fromString(finalizada))).isEqualTo(1);
		mvc.perform(get(ruta + "pendientes").with(tecnico).param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
				.andExpect(jsonPath("$.page.totalPages").value(2));
		mvc.perform(get(ruta + "pendientes").with(operario)).andExpect(status().isForbidden());
		mvc.perform(get(ruta + "mias").with(operario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2));
		mvc.perform(get(ruta + propia).with(operario)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PENDIENTE"));
		mvc.perform(get(ruta + finalizada).with(operario)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("ATENDIDA"));
		mvc.perform(get(ruta + otra).with(operario)).andExpect(status().isNotFound());
		mvc.perform(get(ruta + propia).with(otroOperario)).andExpect(status().isNotFound());
		mvc.perform(get(ruta + fuera).with(operario)).andExpect(status().isNotFound());
		mvc.perform(get(ruta + "mias").accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
	}

	@Test
	void operarioRegistraSolicitudConParadaDeLaMismaMaquina() throws Exception {
		String area = altaArea("Área de solicitud de mantenimiento");
		String otraArea = altaArea("Área ajena de solicitud");
		var responsable = usuarioDeArea("responsable-solicitud-" + UUID.randomUUID(), area, "RESPONSABLE_MANTENIMIENTO");
		String identidad = "operario-solicitud-" + UUID.randomUUID();
		String actor = altaUsuario(identidad, area, true);
		asignarRol(actor, "OPERACION");
		var operario = user(identidad);
		var ajeno = usuarioDeArea("ajeno-solicitud-" + UUID.randomUUID(), otraArea, "OPERACION");
		var sinRol = usuarioDeArea("personal-solicitud-" + UUID.randomUUID(), area, "PERSONAL");
		String linea = altaComo("lineas", """
				{"nombre":"Línea de solicitud","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo","lineaId":"%s","activo":true}
				""".formatted("SOL-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		String otraMaquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Otro equipo","lineaId":"%s","activo":true}
				""".formatted("SOL-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		String parada = altaComo("paradas", """
				{"maquinaId":"%s","lineaId":"%s","inicio":"2026-01-01T10:00:00Z","descripcion":"Equipo detenido"}
				""".formatted(maquina, linea), operario).path("id").asText();
		String datos = """
				{"maquinaId":"%s","paradaId":"%s","descripcion":"  Vibración anormal  ",
				"estado":"COMPLETADA","solicitanteId":"%s","creadaEn":"2000-01-01T00:00:00Z"}
				""".formatted(maquina, parada, UUID.randomUUID());
		enviarAlta("solicitudes-mantenimiento", datos, ajeno).andExpect(status().isForbidden());
		enviarAlta("solicitudes-mantenimiento", datos, sinRol).andExpect(status().isForbidden());
		enviarAlta("solicitudes-mantenimiento", datos.replace(maquina, otraMaquina), operario).andExpect(status().isBadRequest());
		enviarAlta("solicitudes-mantenimiento", datos.replace(maquina, UUID.randomUUID().toString()), operario).andExpect(status().isConflict());
		enviarAlta("solicitudes-mantenimiento", datos.replace(parada, UUID.randomUUID().toString()), operario).andExpect(status().isConflict());
		enviarAlta("solicitudes-mantenimiento", datos.replace("  Vibración anormal  ", "  "), operario).andExpect(status().isBadRequest());
		JsonNode creada = altaComo("solicitudes-mantenimiento", datos, operario);
		assertThat(creada.path("solicitanteId").asText()).isEqualTo(actor);
		assertThat(creada.path("estado").asText()).isEqualTo("PENDIENTE");
		assertThat(creada.path("descripcion").asText()).isEqualTo("Vibración anormal");
		assertThat(creada.path("paradaId").asText()).isEqualTo(parada);
		assertThat(Instant.parse(creada.path("creadaEn").asText())).isAfter(Instant.parse("2000-01-01T00:00:00Z"));
		String sinParada = """
				{"maquinaId":"%s","descripcion":"Otra anomalía"}
				""".formatted(maquina);
		assertThat(altaComo("solicitudes-mantenimiento", sinParada, operario).path("paradaId").isNull()).isTrue();
		mvc.perform(put("/api/v1/solicitudes-mantenimiento/{id}", creada.path("id").asText())
				.with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isMethodNotAllowed());
		mvc.perform(delete("/api/v1/solicitudes-mantenimiento/{id}", creada.path("id").asText())
				.with(responsable).with(csrf())).andExpect(status().isMethodNotAllowed());
		assertThat(jdbc.queryForObject("SELECT descripcion FROM solicitudes_mantenimiento WHERE id = ?", String.class,
				UUID.fromString(creada.path("id").asText()))).isEqualTo("Vibración anormal");
	}

	@Test
	void conservaDestinoSolicitadoTrasLogin() throws Exception {
		var acceso = mvc.perform(get("/recursos.html").accept(MediaType.TEXT_HTML))
				.andExpect(status().is3xxRedirection()).andReturn();
		var sesion = (MockHttpSession) acceso.getRequest().getSession(false);
		assertThat(sesion).isNotNull();
		mvc.perform(post("/login").session(sesion).with(csrf())
					.param("username", "administrador").param("password", "clave-de-prueba"))
				.andExpect(status().is3xxRedirection())
				.andExpect(header().string("Location", endsWith("/recursos.html?continue")));
		var monitoreo = mvc.perform(get("/monitoreo/").accept(MediaType.TEXT_HTML))
				.andExpect(status().is3xxRedirection()).andReturn();
		var sesionMonitoreo = (MockHttpSession) monitoreo.getRequest().getSession(false);
		mvc.perform(post("/login").session(sesionMonitoreo).with(csrf())
					.param("username", "administrador").param("password", "clave-de-prueba"))
				.andExpect(status().is3xxRedirection())
				.andExpect(header().string("Location", endsWith("/monitoreo/?continue")));
	}

	@Test
	void empaquetaArchivosDeMonitoreo() throws Exception {
		for (String archivo : new String[]{"index.html", "app.js", "app.css"}) {
			mvc.perform(get("/monitoreo/" + archivo).with(user("administrador")))
					.andExpect(status().isOk());
		}
	}

	@Test
	void consultaAntecedentesDeMaquinaDesactivadaSinFiltrarInformacionAjena() throws Exception {
		String area = altaArea("Área de antecedentes");
		String otraArea = altaArea("Área ajena de antecedentes");
		var responsable = usuarioDeArea("responsable-antecedentes-" + UUID.randomUUID(), area, "RESPONSABLE_MANTENIMIENTO");
		var tecnico = usuarioDeArea("tecnico-antecedentes-" + UUID.randomUUID(), area, "MANTENIMIENTO");
		var ajeno = usuarioDeArea("ajeno-antecedentes-" + UUID.randomUUID(), otraArea, "MANTENIMIENTO");
		String linea = altaComo("lineas", """
				{"nombre":"Línea antecedentes","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo","lineaId":"%s","activo":true}
				""".formatted("ANT-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		jdbc.update("UPDATE maquinas SET activo = false WHERE id = ?", UUID.fromString(maquina));
		UUID parada = UUID.randomUUID();
		jdbc.update("INSERT INTO paradas (id, maquina_id, descripcion, inicio) VALUES (?, ?, ?, ?)",
				parada, UUID.fromString(maquina), "Falla mecánica", java.sql.Timestamp.from(Instant.parse("2026-01-01T10:00:00Z")));
		UUID ordenAjena = UUID.randomUUID();
		jdbc.update("INSERT INTO ordenes_produccion (id, area_id) VALUES (?, ?)", ordenAjena, UUID.fromString(otraArea));
		UUID paradaAjena = UUID.randomUUID();
		jdbc.update("INSERT INTO paradas (id, maquina_id, orden_id, descripcion) VALUES (?, ?, ?, ?)",
				paradaAjena, UUID.fromString(maquina), ordenAjena, "Falla ajena");
		UUID solicitud = UUID.randomUUID();
		jdbc.update("INSERT INTO solicitudes_mantenimiento (id, parada_id) VALUES (?, ?)", solicitud, parada);
		UUID solicitudAjena = UUID.randomUUID();
		jdbc.update("INSERT INTO solicitudes_mantenimiento (id, parada_id) VALUES (?, ?)", solicitudAjena, paradaAjena);
		UUID intervencionPropia = UUID.randomUUID();
		jdbc.update("INSERT INTO intervenciones (id, maquina_id, estado, diagnostico) VALUES (?, ?, ?, ?)",
				intervencionPropia, UUID.fromString(maquina), "REALIZADA", "Cambio de pieza");
		jdbc.update("INSERT INTO intervenciones (id, solicitud_id, estado) VALUES (?, ?, ?)",
				UUID.randomUUID(), solicitud, "PENDIENTE");
		jdbc.update("INSERT INTO intervenciones (id, solicitud_id, estado) VALUES (?, ?, ?)",
				UUID.randomUUID(), solicitudAjena, "NO VISIBLE");
		String ruta = "/api/v1/maquinas/" + maquina + "/antecedentes/";
		mvc.perform(get(ruta + "paradas").with(tecnico)).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].descripcion").value("Falla mecánica"));
		mvc.perform(get(ruta + "intervenciones").with(tecnico).param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
				.andExpect(jsonPath("$.page.totalPages").value(2));
		mvc.perform(get(ruta + "paradas").with(ajeno)).andExpect(status().isNotFound());
		mvc.perform(get(ruta + "intervenciones").with(ajeno)).andExpect(status().isNotFound());
		mvc.perform(get(ruta + "paradas").accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
		String intento = """
				{"maquinaId":"%s","solicitudId":"%s","estado":"PENDIENTE"}
				""".formatted(maquina, solicitudAjena);
		enviarAlta("intervenciones", intento, tecnico).andExpect(status().isForbidden());
		mvc.perform(put("/api/v1/intervenciones/{id}", intervencionPropia).with(ajeno).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"tecnicoId":"%s","prioridad":"ALTA","fechaObjetivo":"2026-12-20T10:00:00Z"}
                        """.formatted(UUID.randomUUID()))).andExpect(status().isForbidden());
		assertThat(jdbc.queryForObject("SELECT solicitud_id FROM intervenciones WHERE id = ?", UUID.class,
				intervencionPropia)).isNull();
	}

	@Test
	void consultaFichaYBuscaMaquinasActivasYDesactivadasDentroDelArea() throws Exception {
		String area = altaArea("Área consulta de máquinas");
		String areaAjena = altaArea("Área ajena consulta de máquinas");
		var responsable = usuarioDeArea("consulta-responsable-" + UUID.randomUUID(), area, "RESPONSABLE_MANTENIMIENTO");
		var tecnico = usuarioDeArea("consulta-tecnico-" + UUID.randomUUID(), area, "MANTENIMIENTO");
		var externo = usuarioDeArea("consulta-externo-" + UUID.randomUUID(), areaAjena, "MANTENIMIENTO");
		String linea = altaComo("lineas", """
				{"nombre":"Línea consulta","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String prefijo = "FICHA-" + UUID.randomUUID();
		String activa = altaComo("maquinas", """
				{"codigo":"%s-A","nombre":"Prensa","lineaId":"%s","ubicacion":"Nave A","activo":true}
				""".formatted(prefijo, linea), responsable).path("id").asText();
		String inactiva = altaComo("maquinas", """
				{"codigo":"%s-B","nombre":"Prensa antigua","lineaId":"%s","activo":true}
				""".formatted(prefijo, linea), responsable).path("id").asText();
		jdbc.update("UPDATE maquinas SET activo = false WHERE id = ?", UUID.fromString(inactiva));
		UUID documento = UUID.randomUUID();
		jdbc.update("INSERT INTO documentos_maquina (id, maquina_id, nombre, archivo) VALUES (?, ?, ?, ?)",
				documento, UUID.fromString(inactiva), "Manual", "manual.pdf");
		jdbc.update("INSERT INTO historial_estados_operativos (id, maquina_id, estado, recibido_en) VALUES (?, ?, ?, ?)",
				UUID.randomUUID(), UUID.fromString(inactiva), "DETENIDA", java.sql.Timestamp.from(Instant.parse("2026-01-01T10:00:00Z")));
		jdbc.update("INSERT INTO recursos_compatibles (id, maquina_id, linea_id, capacidad_cantidad, capacidad_unidad, capacidad_periodo_segundos) VALUES (?, ?, ?, ?, ?, ?)",
				UUID.randomUUID(), UUID.fromString(inactiva), UUID.fromString(linea), 12, "unidades", 3600);
		mvc.perform(get("/api/v1/maquinas").with(tecnico).param("buscar", prefijo.toLowerCase()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2));
		mvc.perform(get("/api/v1/maquinas").with(externo).param("buscar", prefijo))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get("/api/v1/maquinas/{id}/ficha", inactiva).with(tecnico))
				.andExpect(status().isOk()).andExpect(jsonPath("$.maquina.activo").value(false))
				.andExpect(jsonPath("$.nombreLinea").value("Línea consulta"))
				.andExpect(jsonPath("$.documentos[0].nombre").value("Manual"))
				.andExpect(jsonPath("$.ultimoEstadoRegistrado.estado").value("DETENIDA"))
				.andExpect(jsonPath("$.capacidadesAutorizadas").value(false));
		mvc.perform(get("/api/v1/maquinas/{id}/ficha", activa).with(externo)).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/maquinas/{id}/ficha", inactiva)).andExpect(status().isUnauthorized());
		String identidad = "consulta-ambos-" + UUID.randomUUID();
		String cuenta = altaUsuario(identidad, area, true);
		asignarRol(cuenta, "MANTENIMIENTO");
		asignarRol(cuenta, "OPERACION");
		var produccion = user(identidad);
		mvc.perform(get("/api/v1/maquinas/{id}/ficha", inactiva).with(produccion))
				.andExpect(status().isOk()).andExpect(jsonPath("$.capacidadesAutorizadas").value(true))
				.andExpect(jsonPath("$.capacidades[0].capacidadCantidad").value(12));
	}

	@Test
	void operarioRegistraParadaYUnaEdicionIncompletaNoImpideReanudarla() throws Exception {
		String area = altaArea("Área de parada operativa");
		String areaAjena = altaArea("Área ajena a parada operativa");
		var supervisor = usuarioDeArea("supervisor-parada-" + UUID.randomUUID(), area, "SUPERVISION_PRODUCCION");
		var responsable = usuarioDeArea("responsable-parada-" + UUID.randomUUID(), area, "RESPONSABLE_MANTENIMIENTO");
		String identidad = "operacion-parada-" + UUID.randomUUID();
		String actor = altaUsuario(identidad, area, true);
		asignarRol(actor, "OPERACION");
		var operario = user(identidad);
		var operarioAjeno = usuarioDeArea("operacion-ajena-" + UUID.randomUUID(), areaAjena, "OPERACION");
		var sinRol = usuarioDeArea("personal-parada-" + UUID.randomUUID(), area, "PERSONAL");
		String linea = altaComo("lineas", """
				{"nombre":"Línea operativa","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo","lineaId":"%s","activo":true}
				""".formatted("OP-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		String datos = """
				{"maquinaId":"%s","lineaId":"%s","inicio":"2026-01-01T10:30:00Z","descripcion":"Detenida"}
				""".formatted(maquina, linea);
		enviarAlta("paradas", datos, operarioAjeno).andExpect(status().isForbidden());
		enviarAlta("paradas", datos, sinRol).andExpect(status().isForbidden());
		JsonNode creada = altaComo("paradas", datos, operario);
		assertThat(creada.path("creadoPor").asText()).isEqualTo(actor);
		String id = creada.path("id").asText();
		mvc.perform(put("/api/v1/paradas/{id}", id).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"lineaId":"%s","descripcion":"Descripción nueva"}
						""".formatted(linea)))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/paradas/{id}", id).with(operario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.maquinaId").value(maquina))
				.andExpect(jsonPath("$.inicio").value("2026-01-01T10:30:00Z"))
				.andExpect(jsonPath("$.descripcion").value("Detenida"));
		mvc.perform(post("/api/v1/paradas/{id}/reanudacion", id).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"fin\":\"2026-01-01T11:00:00Z\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.duracionSegundos").value(1800));
	}

	@Test
	void defineDatosDeParadaConResponsableYUnaCausaOpcional() throws Exception {
		String area = altaArea("Área de paradas");
		String identidad = "parada-operador-" + UUID.randomUUID();
		String actor = altaUsuario(identidad, area, true);
		asignarRol(actor, "SUPERVISION_PRODUCCION");
		asignarRol(actor, "RESPONSABLE_MANTENIMIENTO");
		RequestPostProcessor usuario = user(identidad);
		String linea = altaComo("lineas", """
				{"nombre":"Línea de parada","areaId":"%s","activo":true}
				""".formatted(area), usuario).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo","lineaId":"%s","activo":true}
				""".formatted("PAR-" + UUID.randomUUID(), linea), usuario).path("id").asText();
		String orden = altaComo("ordenes-produccion", datosAltaOrden(area, altaVersionParaOrden(true)), usuario)
				.path("id").asText();
		String otroUsuario = altaUsuario("parada-otro-" + UUID.randomUUID(), area, true);
		String datos = """
				{"maquinaId":"%s","lineaId":"%s","ordenId":"%s",
				 "inicio":"2026-01-01T10:30:00Z","descripcion":"  Ruido anormal  ","creadoPor":"%s"}
				""".formatted(maquina, linea, orden, otroUsuario);
		JsonNode parada = altaComo("paradas", datos, usuario);
		assertThat(parada.path("maquinaId").asText()).isEqualTo(maquina);
		assertThat(parada.path("ordenId").asText()).isEqualTo(orden);
		assertThat(Instant.parse(parada.path("inicio").asText())).isEqualTo(Instant.parse("2026-01-01T10:30:00Z"));
		assertThat(parada.path("descripcion").asText()).isEqualTo("Ruido anormal");
		assertThat(parada.path("creadoPor").asText()).isEqualTo(actor);
		assertThat(parada.path("causaId").isNull()).isTrue();
		assertThat(parada.path("activa").asBoolean()).isTrue();
		assertThat(parada.path("duracionSegundos").isNull()).isTrue();
		mvc.perform(get("/api/v1/paradas/{id}", parada.path("id").asText()).with(usuario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.activa").value(true));
		enviarAlta("paradas", datos.replace("\"descripcion\":", "\"fin\":\"2026-01-01T11:00:00Z\",\"descripcion\":"), usuario)
				.andExpect(status().isBadRequest());
		mvc.perform(put("/api/v1/paradas/{id}", parada.path("id").asText()).with(usuario).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(datos.replace("\"descripcion\":", "\"fin\":\"2026-01-01T11:00:00Z\",\"descripcion\":")))
				.andExpect(status().isBadRequest());

		UUID causa = UUID.randomUUID();
		jdbc.update("INSERT INTO causas_parada (id, codigo, nombre, activo) VALUES (?, ?, ?, true)",
				causa, "CAUSA-" + causa, "Falla mecánica");
		JsonNode conCausa = altaComo("paradas", datos.replace("\"creadoPor\"", "\"causaId\":\"" + causa + "\",\"creadoPor\""), usuario);
		assertThat(conCausa.path("causaId").asText()).isEqualTo(causa.toString());
		mvc.perform(put("/api/v1/paradas/{id}", parada.path("id").asText()).with(usuario).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.creadoPor").value(actor));

		enviarAlta("paradas", datos.replace("\"maquinaId\":\"" + maquina + "\",", ""), usuario)
				.andExpect(status().isBadRequest());
		enviarAlta("paradas", datos.replace("\"inicio\":\"2026-01-01T10:30:00Z\",", ""), usuario)
				.andExpect(status().isBadRequest());
		enviarAlta("paradas", datos.replace("  Ruido anormal  ", "   "), usuario)
				.andExpect(status().isBadRequest());
		String urlReanudacion = "/api/v1/paradas/" + parada.path("id").asText() + "/reanudacion";
		mvc.perform(post(urlReanudacion).with(usuario).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"fin\":\"2026-01-01T10:29:59Z\"}"))
				.andExpect(status().isBadRequest());
		mvc.perform(post(urlReanudacion).with(usuario).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"fin\":\"2026-01-01T11:00:00Z\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.activa").value(false))
				.andExpect(jsonPath("$.duracionSegundos").value(1800));
		mvc.perform(post(urlReanudacion).with(usuario).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"fin\":\"2026-01-01T11:00:00Z\"}"))
				.andExpect(status().isConflict());
		String areaAjena = altaArea("Área ajena de la orden");
		jdbc.update("UPDATE ordenes_produccion SET area_id = ?, linea_id = NULL WHERE id = ?",
				UUID.fromString(areaAjena), UUID.fromString(orden));
		mvc.perform(get("/api/v1/paradas/{id}", parada.path("id").asText()).with(usuario))
				.andExpect(status().isNotFound());
		enviarAlta("paradas", datos, usuario).andExpect(status().isForbidden());
		UUID historialId = UUID.randomUUID();
		jdbc.update("INSERT INTO historial_causas_parada (id, parada_id, causa_nueva_id) VALUES (?, ?, ?)",
				historialId, UUID.fromString(parada.path("id").asText()), causa);
		mvc.perform(get("/api/v1/historial-causas-parada/{id}", historialId).with(usuario))
				.andExpect(status().isNotFound());
	}

	@Test
	void conservaHistorialAlConfirmarYCorregirCausaDeParada() throws Exception {
		String area = altaArea("Área de causas");
		String identidad = "causas-" + UUID.randomUUID();
		String actor = altaUsuario(identidad, area, true);
		asignarRol(actor, "SUPERVISION_PRODUCCION");
		asignarRol(actor, "RESPONSABLE_MANTENIMIENTO");
		RequestPostProcessor usuario = user(identidad);
		String linea = altaComo("lineas", """
				{"nombre":"Línea","areaId":"%s","activo":true}
				""".formatted(area), usuario).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo","lineaId":"%s","activo":true}
				""".formatted("HIS-" + UUID.randomUUID(), linea), usuario).path("id").asText();
		String datos = """
				{"maquinaId":"%s","lineaId":"%s","inicio":"2026-01-01T10:30:00Z","descripcion":"Parada"}
				""".formatted(maquina, linea);
		String parada = altaComo("paradas", datos, usuario).path("id").asText();
		UUID causaUno = UUID.randomUUID();
		UUID causaDos = UUID.randomUUID();
		jdbc.update("INSERT INTO causas_parada (id, codigo, nombre, activo) VALUES (?, ?, ?, true)", causaUno, causaUno.toString(), "Mecánica");
		jdbc.update("INSERT INTO causas_parada (id, codigo, nombre, activo) VALUES (?, ?, ?, true)", causaDos, causaDos.toString(), "Eléctrica");
		String ruta = "/api/v1/paradas/" + parada + "/causa";
		mvc.perform(post(ruta).with(usuario).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"causaId\":\"" + causaUno + "\",\"motivo\":\"Confirmación\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.causaId").value(causaUno.toString()));
		mvc.perform(post(ruta).with(usuario).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"causaId\":\"" + causaDos + "\",\"motivo\":\"Corrección\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.causaId").value(causaDos.toString()));
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM historial_causas_parada
				WHERE parada_id = ? AND causa_anterior_id IS NULL AND causa_nueva_id = ?
				AND responsable_id = ? AND cambiado_en IS NOT NULL
				""", Long.class, UUID.fromString(parada), causaUno, UUID.fromString(actor))).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM historial_causas_parada
				WHERE parada_id = ? AND causa_anterior_id = ? AND causa_nueva_id = ?
				AND responsable_id = ? AND motivo = 'Corrección' AND cambiado_en IS NOT NULL
				""", Long.class, UUID.fromString(parada), causaUno, causaDos, UUID.fromString(actor))).isEqualTo(1);
		mvc.perform(put("/api/v1/paradas/{id}", parada).with(usuario).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isBadRequest());
		mvc.perform(post(ruta).with(user("sin-rol")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"causaId\":\"" + causaUno + "\"}"))
				.andExpect(status().isForbidden());
	}

	@Test
	void conservaLaAuditoriaDeAltasEdicionesYEliminacionesDelCatalogo() throws Exception {
		String codigo = "HIST-" + UUID.randomUUID();
		String datosProducto = """
				{"codigo":"%s","nombre":"%s","unidad":"ud","activo":true}
				""";
		String producto = alta("productos", datosProducto.formatted(codigo, "Pieza")).path("id").asText();
		String datosVersion = "{\"productoId\":\"%s\",\"version\":%d}";
		String version = alta("versiones-producto", datosVersion.formatted(producto, 1)).path("id").asText();
		String operacion = altaOperacionProducto(version, "Corte", 1);
		String articulo = alta("articulos", """
				{"codigo":"%s","nombre":"Chapa","categoria":"Materia prima","unidad":"kg"}
				""".formatted("HIST-MAT-" + UUID.randomUUID())).path("id").asText();
		String linea = alta("lineas", """
				{"nombre":"Línea del historial","areaId":"%s","activo":true}
				""".formatted(areaPruebas)).path("id").asText();

		String datosMaterial = "{\"operacionId\":\"%s\",\"articuloId\":\"%s\",\"cantidadPorUnidad\":%s}";
		String material = alta("materiales-requeridos", datosMaterial.formatted(operacion, articulo, "2.5"))
				.path("id").asText();
		String datosRecurso = """
				{"operacionId":"%s","lineaId":"%s","capacidadCantidad":%d,
				 "capacidadUnidad":"unidades","capacidadPeriodoSegundos":3600}
				""";
		String recurso = alta("recursos-compatibles", datosRecurso.formatted(operacion, linea, 10)).path("id").asText();

		mvc.perform(put("/api/v1/materiales-requeridos/{id}", material).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosMaterial.formatted(operacion, articulo, "0")))
				.andExpect(status().isBadRequest());

		record Caso(String endpoint, String tabla, String id, String edicion, String campo, String antes, String despues) {}
		record Entrada(String accion, String anterior, String nuevo) {}
		UUID actor = usuarios.findTop2ByReferenciaAutenticacion("operador").getFirst().getId();

		// Borrar las asociaciones antes de la operación, la versión y el producto.
		for (Caso caso : new Caso[]{
				new Caso("materiales-requeridos", "materiales_requeridos", material,
						datosMaterial.formatted(operacion, articulo, "3"), "cantidadPorUnidad", "2.5", "3"),
				new Caso("recursos-compatibles", "recursos_compatibles", recurso,
						datosRecurso.formatted(operacion, linea, 12), "capacidadCantidad", "10", "12"),
				new Caso("operaciones-producto", "operaciones_producto", operacion,
						"{\"versionId\":\"%s\",\"nombre\":\"Pulido\",\"secuencia\":1}".formatted(version),
						"nombre", "Corte", "Pulido"),
				new Caso("versiones-producto", "versiones_producto", version, datosVersion.formatted(producto, 2),
						"version", "1", "2"),
				new Caso("productos", "productos", producto, datosProducto.formatted(codigo, "Pieza lista"),
						"nombre", "Pieza", "Pieza lista")
		}) {
			String ruta = "/api/v1/" + caso.endpoint() + "/{id}";
			mvc.perform(put(ruta, caso.id()).with(user("operador")).with(csrf())
							.contentType(MediaType.APPLICATION_JSON).content(caso.edicion()))
					.andExpect(status().isOk());
			mvc.perform(delete(ruta, caso.id()).with(user("operador")).with(csrf()))
					.andExpect(status().isNoContent());

			var entradas = jdbc.query("""
					SELECT accion, valores_anteriores ->> ? AS anterior, valores_nuevos ->> ? AS nuevo
					FROM auditoria_cambios
					WHERE entidad = ? AND registro_id = ? AND usuario_id = ? AND ocurrido_en IS NOT NULL
					""", (fila, numero) -> new Entrada(fila.getString("accion"),
					fila.getString("anterior"), fila.getString("nuevo")),
					caso.campo(), caso.campo(), caso.tabla(), UUID.fromString(caso.id()), actor);
			assertThat(entradas).containsExactlyInAnyOrder(
					new Entrada("CREAR", null, caso.antes()),
					new Entrada("ACTUALIZAR", caso.antes(), caso.despues()),
					new Entrada("ELIMINAR", caso.despues(), null));
		}
	}

	@Test
	void revierteEdicionDelProductoSiFallaElHistorial() throws Exception {
		String codigo = "HIST-ROLL-" + UUID.randomUUID();
		String datos = """
				{"codigo":"%s","nombre":"Pieza","unidad":"ud","activo":true}
				""".formatted(codigo);
		UUID id = UUID.fromString(alta("productos", datos).path("id").asText());
		jdbc.execute("""
				ALTER TABLE auditoria_cambios ADD CONSTRAINT prueba_rechazar_historial_producto
				CHECK (registro_id IS DISTINCT FROM '%s'::uuid OR accion IS DISTINCT FROM 'ACTUALIZAR') NOT VALID
				""".formatted(id));
		try {
			mvc.perform(put("/api/v1/productos/{id}", id).with(user("operador")).with(csrf())
							.contentType(MediaType.APPLICATION_JSON).content(datos.replace("Pieza", "Pieza editada")))
					.andExpect(status().isBadRequest());
			assertThat(jdbc.queryForObject("SELECT nombre FROM productos WHERE id = ?", String.class, id))
					.isEqualTo("Pieza");
			assertThat(jdbc.queryForList("SELECT accion FROM auditoria_cambios WHERE registro_id = ?", String.class, id))
					.containsExactly("CREAR");
		} finally {
			jdbc.execute("ALTER TABLE auditoria_cambios DROP CONSTRAINT prueba_rechazar_historial_producto");
		}
	}

	@Test
	void consultaRecursosPorOperacionSinExponerRecursosDeOtraArea() throws Exception {
		String version = alta("versiones-producto", "{\"version\":1}").path("id").asText();
		String corte = altaOperacionProducto(version, "Corte", 1);
		String empaque = altaOperacionProducto(version, "Empaque", 2);
		String linea = alta("lineas", """
				{"nombre":"Línea compatible","areaId":"%s","activo":true}
				""".formatted(areaPruebas)).path("id").asText();
		String datos = """
				{"operacionId":"%s","lineaId":"%s"}
				""";
		String recursoCorte = alta("recursos-compatibles", datos.formatted(corte, linea)).path("id").asText();
		alta("recursos-compatibles", datos.formatted(empaque, linea));

		mvc.perform(get("/api/v1/recursos-compatibles").param("operacionId", corte).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(recursoCorte))
				.andExpect(jsonPath("$.content[0].lineaId").value(linea));

		var externo = usuarioDeArea("supervisor-recursos-externo", altaArea("Área externa para compatibilidad"),
				"SUPERVISION_PRODUCCION");
		mvc.perform(get("/api/v1/recursos-compatibles").param("operacionId", corte).with(externo))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(0));
		enviarAlta("recursos-compatibles", datos.formatted(corte, linea), externo)
				.andExpect(status().isForbidden());

		String sinRecurso = "{\"operacionId\":\"%s\"}".formatted(corte);
		enviarAlta("recursos-compatibles", sinRecurso, user("operador")).andExpect(status().isBadRequest());
		mvc.perform(put("/api/v1/recursos-compatibles/{id}", recursoCorte).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(sinRecurso))
				.andExpect(status().isBadRequest());
		enviarAlta("recursos-compatibles", "{\"lineaId\":\"%s\"}".formatted(linea), user("operador"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void consultaMaterialesPorOperacionYExigeCantidadPositiva() throws Exception {
		String version = alta("versiones-producto", "{\"version\":1}").path("id").asText();
		String corte = altaOperacionProducto(version, "Corte", 1);
		String empaque = altaOperacionProducto(version, "Empaque", 2);
		String articulo = alta("articulos", """
				{"codigo":"%s","nombre":"Chapa","categoria":"Materia prima","unidad":"kg"}
				""".formatted("MAT-" + UUID.randomUUID())).path("id").asText();
		String datos = """
				{"operacionId":"%s","articuloId":"%s","cantidadPorUnidad":%s}
				""";
		String material = alta("materiales-requeridos", datos.formatted(corte, articulo, "2.5")).path("id").asText();
		alta("materiales-requeridos", datos.formatted(empaque, articulo, "1"));

		for (String cantidadInvalida : new String[]{"null", "0", "-1"}) {
			enviarAlta("materiales-requeridos", datos.formatted(corte, articulo, cantidadInvalida), user("operador"))
					.andExpect(status().isBadRequest());
		}
		mvc.perform(put("/api/v1/materiales-requeridos/{id}", material).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datos.formatted(corte, articulo, "0")))
				.andExpect(status().isBadRequest());

		mvc.perform(get("/api/v1/materiales-requeridos").param("operacionId", corte).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(material))
				.andExpect(jsonPath("$.content[0].articuloId").value(articulo))
				.andExpect(jsonPath("$.content[0].cantidadPorUnidad").value(2.5));
	}

	@Test
	void actualizaCapacidadSinVolverAEnviarLaOperacion() throws Exception {
		String version = alta("versiones-producto", "{\"version\":1}").path("id").asText();
		String corte = altaOperacionProducto(version, "Corte", 1);
		String empaque = altaOperacionProducto(version, "Empaque", 2);
		String linea = alta("lineas", """
				{"nombre":"Línea para editar capacidad","areaId":"%s","activo":true}
				""".formatted(areaPruebas)).path("id").asText();
		String compatible = alta("recursos-compatibles", """
				{"operacionId":"%s","lineaId":"%s"}
				""".formatted(corte, linea)).path("id").asText();

		String ruta = "/api/v1/recursos-compatibles/{id}";
		mvc.perform(put(ruta, compatible).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"lineaId":"%s","capacidadCantidad":12.5,
								 "capacidadUnidad":"unidades","capacidadPeriodoSegundos":3600}
								""".formatted(linea)))
				.andExpect(status().isOk());

		mvc.perform(get(ruta, compatible).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.operacionId").value(corte))
				.andExpect(jsonPath("$.capacidadCantidad").value(12.5));

		mvc.perform(put(ruta, compatible).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"operacionId":"%s","lineaId":"%s"}
								""".formatted(empaque, linea)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.operacionId").value(empaque));
	}

	@Test
	void registraCapacidadCompatibleYRechazaCodigoDeMaquinaDuplicado() throws Exception {
		JsonNode lineaRegistrada = alta("lineas", """
				{"nombre":"Línea de capacidad","areaId":"%s","capacidad":"25.5",
				 "unidadCapacidad":"unidades","periodoCapacidad":"3600 seconds","activo":true}
				""".formatted(areaPruebas));
		String linea = lineaRegistrada.path("id").asText();
		assertThat(lineaRegistrada.path("capacidad").decimalValue()).isEqualByComparingTo("25.5");
		assertThat(lineaRegistrada.path("unidadCapacidad").asText()).isEqualTo("unidades");
		assertThat(lineaRegistrada.path("periodoCapacidad").asText()).isEqualTo("01:00:00");
		String codigo = "CAP-" + UUID.randomUUID();
		String datosMaquina = """
				{"codigo":"%s","nombre":"Máquina de capacidad","lineaId":"%s","activo":true}
				""".formatted(codigo, linea);
		String maquina = alta("maquinas", datosMaquina).path("id").asText();
		enviarAlta("maquinas", datosMaquina.replace(codigo, " " + codigo + " "), user("operador"))
				.andExpect(status().isConflict());
		enviarAlta("maquinas", datosMaquina.replace(codigo, "   "), user("operador"))
				.andExpect(status().isBadRequest());
		String otraMaquina = alta("maquinas", datosMaquina.replace(codigo, "OTRA-" + codigo)).path("id").asText();
		mvc.perform(put("/api/v1/maquinas/{id}", otraMaquina).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosMaquina))
				.andExpect(status().isConflict());

		String version = alta("versiones-producto", "{\"version\":1}").path("id").asText();
		String operacion = altaOperacionProducto(version, "Corte", 1);
		String datos = """
				{"operacionId":"%s","maquinaId":"%s","lineaId":"%s","capacidadCantidad":12.5,
				 "capacidadUnidad":"unidades","capacidadPeriodoSegundos":3600}
				""".formatted(operacion, maquina, linea);
		JsonNode compatible = alta("recursos-compatibles", datos);
		String id = compatible.path("id").asText();
		mvc.perform(get("/api/v1/recursos-compatibles/{id}", id).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.operacionId").value(operacion))
				.andExpect(jsonPath("$.capacidadCantidad").value(12.5))
				.andExpect(jsonPath("$.capacidadUnidad").value("unidades"))
				.andExpect(jsonPath("$.capacidadPeriodoSegundos").value(3600));
		enviarAlta("recursos-compatibles", datos.replace("\"capacidadUnidad\":\"unidades\"",
				"\"capacidadUnidad\":null"), user("operador")).andExpect(status().isBadRequest());
	}

	@Test
	void auditaCambiosYRechazaNuevasAsignacionesDesactivadas() throws Exception {
		String lineaDatos = """
				{"nombre":"Línea auditable","areaId":"%s","activo":true}
				""".formatted(areaPruebas);
		String linea = alta("lineas", lineaDatos).path("id").asText();
		String maquinaDatos = """
				{"codigo":"%s","nombre":"Equipo","lineaId":"%s","activo":true}
				""".formatted("AUD-" + UUID.randomUUID(), linea);
		String maquina = alta("maquinas", maquinaDatos).path("id").asText();
		String version = alta("versiones-producto", "{\"version\":1}").path("id").asText();
		String operacion = altaOperacionProducto(version, "Corte", 1);
		String datosCompatible = """
				{"operacionId":"%s","maquinaId":"%s","lineaId":"%s"}
				""".formatted(operacion, maquina, linea);
		String compatible = alta("recursos-compatibles", datosCompatible).path("id").asText();

		mvc.perform(put("/api/v1/maquinas/{id}", maquina).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(maquinaDatos.replace("true", "false")))
				.andExpect(status().isOk());
		enviarAlta("recursos-compatibles", datosCompatible, user("operador"))
				.andExpect(status().isConflict());
		mvc.perform(put("/api/v1/recursos-compatibles/{id}", compatible).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosCompatible))
				.andExpect(status().isOk());

		String actor = usuarios.findTop2ByReferenciaAutenticacion("operador").getFirst().getId().toString();
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM auditoria_cambios WHERE entidad = 'maquinas' AND registro_id = ?
				AND accion = 'ACTUALIZAR' AND usuario_id = ? AND ocurrido_en IS NOT NULL
				AND (valores_anteriores ->> 'activo')::boolean = true
				AND (valores_nuevos ->> 'activo')::boolean = false
				""", Long.class, UUID.fromString(maquina), UUID.fromString(actor))).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM auditoria_cambios WHERE entidad = 'lineas' AND registro_id = ?
				AND accion = 'CREAR' AND usuario_id = ? AND ocurrido_en IS NOT NULL
				""", Long.class, UUID.fromString(linea), UUID.fromString(actor))).isEqualTo(1);
		mvc.perform(put("/api/v1/lineas/{id}", linea).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(lineaDatos.replace("true", "false")))
				.andExpect(status().isOk());
		String orden = guardarOrdenConLinea(altaLineaPersonal("Línea de origen para la orden"), "BORRADOR");
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", orden).with(user("operador")).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datosTrasladoOrden(linea)))
				.andExpect(status().isConflict());
	}

	@Test
	void revierteCambioDeMaquinaSiFallaLaAuditoria() throws Exception {
		String linea = alta("lineas", """
				{"nombre":"Línea de auditoría","areaId":"%s","activo":true}
				""".formatted(areaPruebas)).path("id").asText();
		String datos = """
				{"codigo":"%s","nombre":"Máquina","lineaId":"%s","activo":true}
				""".formatted("ROLL-" + UUID.randomUUID(), linea);
		String maquina = alta("maquinas", datos).path("id").asText();
		jdbc.execute("""
				ALTER TABLE auditoria_cambios ADD CONSTRAINT prueba_rechazar_cambio_maquina
				CHECK (registro_id IS DISTINCT FROM '%s'::uuid) NOT VALID
				""".formatted(maquina));
		try {
			mvc.perform(put("/api/v1/maquinas/{id}", maquina).with(user("operador")).with(csrf())
							.contentType(MediaType.APPLICATION_JSON).content(datos.replace("true", "false")))
					.andExpect(status().isBadRequest());
			assertThat(jdbc.queryForObject("SELECT activo FROM maquinas WHERE id = ?", Boolean.class,
					UUID.fromString(maquina))).isTrue();
		} finally {
			jdbc.execute("ALTER TABLE auditoria_cambios DROP CONSTRAINT prueba_rechazar_cambio_maquina");
		}
	}

	@Test
	@WithMockUser(username = "sin-cuenta-en-aplicacion", roles = "ADMIN")
	void seguridadDeMetodoExigeCuentaYRolDePostgresql() {
		assertThatThrownBy(() -> personas.findAll(PageRequest.of(0, 10))).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void conservaAutenticacionBasicaYFlujoCsrf() throws Exception {
		RequestPostProcessor admin = httpBasic("administrador", "clave-de-prueba");
		mvc.perform(get("/api/v1/csrf").accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
		var resultado = mvc.perform(get("/api/v1/csrf").with(admin)).andExpect(status().isOk()).andReturn();
		var sesion = (MockHttpSession) resultado.getRequest().getSession(false);
		JsonNode csrf = jsonMapper.readTree(resultado.getResponse().getContentAsString());
		String nuevaArea = """
				{"nombre":"Área con token CSRF","activo":true}
				""";
		assertThat(sesion).isNotNull();
		mvc.perform(post("/api/v1/areas").with(admin).session(sesion)
						.contentType(MediaType.APPLICATION_JSON).content(nuevaArea))
				.andExpect(status().isForbidden());
		mvc.perform(post("/api/v1/areas").with(admin).session(sesion)
						.header(csrf.path("headerName").asText(), csrf.path("token").asText())
						.contentType(MediaType.APPLICATION_JSON).content(nuevaArea))
				.andExpect(status().isCreated());
	}

	@Test
	void preservesJsonbDecimalPrecision() throws Exception {
		String linea = alta("lineas", """
				{"nombre":"Mediciones","areaId":"%s"}
				""".formatted(areaPruebas)).path("id").asText();
		String maquina = alta("maquinas", """
				{"codigo":"MEDICION","lineaId":"%s"}
				""".formatted(linea)).path("id").asText();
		MensajeRecibido mensaje = new MensajeRecibido();
		mensaje.setMaquina(maquinas.findById(UUID.fromString(maquina)).orElseThrow());
		mensajes.saveAndFlush(mensaje);

		String decimal = "1.12345678901234567890123456789";
		String body = mvc.perform(post("/api/v1/mediciones-maquina").with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"valor\":" + decimal + ",\"mensajeId\":\"" + mensaje.getId() + "\"}"))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();

		String id = jsonMapper.readTree(body).path("id").asText();
		String saved = mvc.perform(get("/api/v1/mediciones-maquina/{id}", id).with(user("operador")))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		assertThat(jsonMapper.readTree(saved).path("valor").decimalValue()).isEqualByComparingTo(decimal);
	}

	@Test
	void registraPersonaYRechazaIdentificacionDuplicada() throws Exception {
		String usuario = altaUsuario("cuenta-persona", areaPruebas, true);
		String datos = """
				{"identificacion":" CI-123 ","nombre":"Ana","activo":true,"usuarioId":"%s"}
				""".formatted(usuario);
		JsonNode persona = alta("personas", datos);
		String id = persona.path("id").asText();
		assertThat(persona.path("identificacion").asText()).isEqualTo("CI-123");
		assertThat(persona.path("usuarioId").asText()).isEqualTo(usuario);
		enviarAlta("personas", datos.replace(" CI-123 ", "CI-123"), user("operador"))
				.andExpect(status().isConflict());
		enviarAlta("personas", """
				{"identificacion":" ","nombre":"Ana","activo":true}
				""", user("operador")).andExpect(status().isBadRequest());

		mvc.perform(put("/api/v1/personas/{id}", id).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"identificacion":"CI-123","nombre":"Ana","activo":false,"usuarioId":"%s"}
								""".formatted(usuario)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.activo").value(false))
				.andExpect(jsonPath("$.usuarioId").value(usuario));
		mvc.perform(get("/api/v1/personas/{id}", id).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.activo").value(false));
	}

	@Test
	void limitaPersonasPeriodosYCapacitacionesAlAreaAsignada() throws Exception {
		String area = altaArea("Personal local");
		String externa = altaArea("Personal externo");
		RequestPostProcessor personal = usuarioDeArea("personal-local", area, "PERSONAL");
		RequestPostProcessor otroPersonal = usuarioDeArea("personal-externo", externa, "PERSONAL");
		RequestPostProcessor supervisor = usuarioDeArea("supervisor-personal", area, "SUPERVISION_PRODUCCION");
		String datos = """
				{"identificacion":"%s","nombre":"Persona sin cuenta","activo":true,"areaId":"%s"}
				""";
		JsonNode propia = altaComo("personas", datos.formatted("PERSONA-LOCAL", area), personal);
		String id = propia.path("id").asText();
		assertThat(propia.path("usuarioId").isNull()).isTrue();
		assertThat(propia.path("areaId").asText()).isEqualTo(area);
		String ajena = altaComo("personas", datos.formatted("PERSONA-AJENA", externa), otroPersonal).path("id").asText();
		UUID sinArea = UUID.randomUUID();
		jdbc.update("INSERT INTO personas (id, identificacion, nombre, activo) VALUES (?, ?, 'Sin área', true)",
				sinArea, "LEGADO-SIN-AREA");
		mvc.perform(get("/api/v1/personas").with(supervisor).param("size", "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(id));
		mvc.perform(get("/api/v1/personas/{id}", ajena).with(personal)).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/personas/{id}", sinArea).with(personal)).andExpect(status().isNotFound());
		enviarAlta("personas", datos.formatted("NO-AUTORIZADA", area), supervisor)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.detail").value("La cuenta no tiene permiso para esta operación."));
		mvc.perform(put("/api/v1/personas/{id}", id).with(personal).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datos.formatted("PERSONA-LOCAL", externa)))
				.andExpect(status().isForbidden());
		enviarAlta("personas", """
				{"identificacion":"SIN-AREA","nombre":"Sin clasificación","activo":true}
				""", personal).andExpect(status().isBadRequest());

		String periodo = """
				{"personaId":"%s","tipo":"AUSENCIA","inicio":"2026-11-23T08:00:00Z","fin":"2026-11-23T10:00:00Z"}
				""";
		altaComo("periodos-personal", periodo.formatted(id), personal);
		String periodoAjeno = altaComo("periodos-personal", periodo.formatted(ajena), otroPersonal).path("id").asText();
		mvc.perform(get("/api/v1/periodos-personal").with(supervisor).param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1));
		mvc.perform(get("/api/v1/periodos-personal/{id}", periodoAjeno).with(supervisor))
				.andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/periodos-personal/consulta").with(personal)
						.param("personaId", ajena).param("desde", "2026-11-23T00:00:00Z").param("hasta", "2026-11-24T00:00:00Z"))
				.andExpect(status().isNotFound());

		String capacitacion = altaComo("capacitaciones", """
				{"codigo":"CAP-AREA","nombre":"Trabajo seguro","activo":true}
				""", personal).path("id").asText();
		String vigencia = """
				{"personaId":"%s","capacitacionId":"%s","obtenidaEn":"2026-11-16"}
				""";
		String vigente = altaComo("persona-capacitaciones", vigencia.formatted(id, capacitacion), personal).path("id").asText();
		altaComo("persona-capacitaciones", vigencia.formatted(ajena, capacitacion), otroPersonal);
		mvc.perform(get("/api/v1/persona-capacitaciones").with(supervisor).param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(vigente));
		enviarAlta("persona-capacitaciones", vigencia.formatted(ajena, capacitacion), personal)
				.andExpect(status().isForbidden());

		String cuenta = altaUsuario("cuenta-varias-areas", area, true);
		jdbc.update("UPDATE usuarios SET areas_ids = ARRAY[?, ?] WHERE id = ?",
				UUID.fromString(area), UUID.fromString(externa), UUID.fromString(cuenta));
		String areaExplicita = altaComo("personas", agregarCampo(datos.formatted("AREA-EXPLICITA", area),
				"usuarioId", cuenta), personal).path("id").asText();
		mvc.perform(get("/api/v1/personas/{id}", areaExplicita).with(otroPersonal))
				.andExpect(status().isNotFound());
	}

	@Test
	void registraTurnoNocturnoYConsultaPeriodosQueSeSolapan() throws Exception {
		String persona = altaPersona("CI-TURNOS", "Rosa", true);
		String turno = alta("turnos", """
				{"nombre":"Noche","inicio":"22:00:00","fin":"06:00:00"}
				""").path("id").asText();
		alta("periodos-personal", """
				{"personaId":"%s","turnoId":"%s","tipo":"TURNO",
				"inicio":"2026-11-24T22:00:00-04:00","fin":"2026-11-25T06:00:00-04:00"}
				""".formatted(persona, turno));
		alta("periodos-personal", """
				{"personaId":"%s","tipo":"AUSENCIA","motivo":"Permiso",
				"inicio":"2026-11-25T04:00:00Z","fin":"2026-11-25T05:00:00Z"}
				""".formatted(persona));
		alta("periodos-personal", """
				{"personaId":"%s","tipo":"DISPONIBILIDAD",
				"inicio":"2026-11-25T06:00:00Z","fin":"2026-11-25T07:00:00Z"}
				""".formatted(persona));

		mvc.perform(get("/api/v1/periodos-personal/consulta").with(user("operador"))
						.param("personaId", persona)
						.param("desde", "2026-11-25T04:00:00Z")
						.param("hasta", "2026-11-25T06:00:00Z"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[0].turnoId").value(turno))
				.andExpect(jsonPath("$.content[1].tipo").value("AUSENCIA"));
		mvc.perform(get("/api/v1/periodos-personal/consulta").with(user("operador"))
						.param("personaId", persona)
						.param("desde", "2026-11-25T04:00:00Z")
						.param("hasta", "2026-11-25T06:00:00.000000100Z"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(3));
	}

	@Test
	void rechazaTurnosSinDuracionYPeriodosInvalidos() throws Exception {
		enviarAlta("turnos", """
				{"nombre":"Inválido","inicio":"06:00:00","fin":"06:00:00"}
				""", user("operador")).andExpect(status().isBadRequest());
		enviarAlta("turnos", """
				{"nombre":"Inválido","inicio":"06:00:00","fin":"06:00:00.000000100"}
				""", user("operador")).andExpect(status().isBadRequest());
		String persona = altaPersona("CI-PERIODO", "Luis", true);
		String periodo = """
				{"personaId":"%s","tipo":"%s","inicio":"2026-11-24T12:00:00Z","fin":"%s"}
				""";
		enviarAlta("periodos-personal", periodo.formatted(persona, "AUSENCIA", "2026-11-24T11:00:00Z"),
				user("operador")).andExpect(status().isBadRequest());
		enviarAlta("periodos-personal", periodo.formatted(persona, "AUSENCIA", "2026-11-24T12:00:00.000000100Z"),
				user("operador")).andExpect(status().isBadRequest());
		enviarAlta("periodos-personal", periodo.formatted(persona, "TURNO", "2026-11-24T13:00:00Z"),
				user("operador")).andExpect(status().isBadRequest());
		enviarAlta("periodos-personal", periodo.formatted(persona, "OTRO", "2026-11-24T13:00:00Z"),
				user("operador")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/periodos-personal/consulta").with(user("operador"))
						.param("personaId", persona)
						.param("desde", "2026-11-24T12:00:00Z")
						.param("hasta", "2026-11-24T12:00:00Z"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void conservaCapacitacionesVencidasYValidaFechas() throws Exception {
		String persona = altaPersona("CI-CAP", "Isa", false);
		String capacitacion = alta("capacitaciones", """
				{"codigo":"SEG","nombre":"Seguridad","activo":true}
				""").path("id").asText();
		String datos = """
				{"personaId":"%s","capacitacionId":"%s","obtenidaEn":"2020-01-01","venceEn":%s}
				""";
		JsonNode vencida = alta("persona-capacitaciones", datos.formatted(persona, capacitacion, "\"2021-01-01\""));
		assertThat(vencida.path("venceEn").asText()).isEqualTo("2021-01-01");
		JsonNode permanente = alta("persona-capacitaciones", datos.formatted(persona, capacitacion, "null"));
		assertThat(permanente.path("venceEn").isNull()).isTrue();
		enviarAlta("persona-capacitaciones", datos.formatted(persona, capacitacion, "\"2019-12-31\""),
				user("operador")).andExpect(status().isBadRequest());
		enviarAlta("persona-capacitaciones", datos.formatted(persona, UUID.randomUUID(), "null"),
				user("operador")).andExpect(status().isConflict());
	}

	@Test
	void guardaRequisitosDeLineaYLosConsultaDesdeLaTarea() throws Exception {
		String linea = altaLineaPersonal("Línea de requisitos");
		String seguridad = altaCapacitacionPersonal("REQ-SEGURIDAD", true);
		String anterior = altaCapacitacionPersonal("REQ-ANTERIOR", true);
		String tecnica = altaCapacitacionPersonal("REQ-TECNICA", true);
		String mantenida = alta("capacitaciones-requeridas-linea", requisitoLinea(linea, seguridad, 1)).path("id").asText();
		String reemplazada = alta("capacitaciones-requeridas-linea", requisitoLinea(linea, anterior, 1)).path("id").asText();
		RequestPostProcessor personal = usuarioDeArea("personal-requisitos", areaPruebas, "PERSONAL");
		RequestPostProcessor supervisor = usuarioDeArea("supervisor-requisitos", areaPruebas, "SUPERVISION_PRODUCCION");

		mvc.perform(put("/api/v1/lineas/{id}/requisitos-personal", linea).with(personal).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"dotacionMinima":3,"capacitaciones":[
									{"capacitacionId":"%s","cantidadPersonas":2},
									{"capacitacionId":"%s","cantidadPersonas":1}
								]}
								""".formatted(seguridad, tecnica)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.lineaId").value(linea))
				.andExpect(jsonPath("$.dotacionMinima").value(3))
				.andExpect(jsonPath("$.capacitaciones.length()").value(2));
		mvc.perform(get("/api/v1/capacitaciones-requeridas-linea/{id}", mantenida).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.cantidadPersonas").value(2));
		mvc.perform(get("/api/v1/capacitaciones-requeridas-linea/{id}", reemplazada).with(supervisor))
				.andExpect(status().isNotFound());
		mvc.perform(put("/api/v1/lineas/{id}", linea).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"nombre":"Línea renombrada","areaId":"%s"}
								""".formatted(areaPruebas)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.dotacionMinima").value(3));

		String orden = guardarOrdenProgramada(linea);
		String tarea = alta("operaciones-orden", """
				{"ordenId":"%s","secuencia":1}
				""".formatted(orden)).path("id").asText();
		JsonNode porLinea = deserializar(mvc.perform(get("/api/v1/lineas/{id}/requisitos-personal", linea).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.operacionOrdenId").isEmpty()));
		JsonNode porTarea = deserializar(mvc.perform(get("/api/v1/operaciones-orden/{id}/requisitos-personal", tarea)
						.with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.lineaId").value(linea))
				.andExpect(jsonPath("$.operacionOrdenId").value(tarea))
				.andExpect(jsonPath("$.dotacionMinima").value(3)));
		assertThat(porTarea.path("capacitaciones")).isEqualTo(porLinea.path("capacitaciones"));

		mvc.perform(put("/api/v1/lineas/{id}/requisitos-personal", linea).with(personal).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"dotacionMinima":0,"capacitaciones":[]}
								"""))
				.andExpect(status().isOk()).andExpect(jsonPath("$.dotacionMinima").value(0))
				.andExpect(jsonPath("$.capacitaciones").isEmpty());
	}

	@Test
	void validaRequisitosDePersonalYRestringeAccesoPorRolYArea() throws Exception {
		String linea = altaLineaPersonal("Línea de validaciones");
		String capacitacion = altaCapacitacionPersonal("REQ-VALIDA", true);
		String inactiva = altaCapacitacionPersonal("REQ-INACTIVA", false);
		String externa = altaArea("Área ajena de requisitos");
		RequestPostProcessor personalAjeno = usuarioDeArea("personal-ajeno-requisitos", externa, "PERSONAL");
		RequestPostProcessor supervisor = usuarioDeArea("supervisor-validaciones", areaPruebas, "SUPERVISION_PRODUCCION");
		RequestPostProcessor operador = user("operador");
		String ruta = "/api/v1/lineas/{id}/requisitos-personal";
		String cuerpo = """
				{"dotacionMinima":2,"capacitaciones":[%s]}
				""";
		String valido = cuerpo.formatted(requisitoCapacitacion(capacitacion, 1));
		mvc.perform(get(ruta, linea).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
		mvc.perform(get(ruta, linea).with(personalAjeno)).andExpect(status().isNotFound());
		mvc.perform(put(ruta, linea).with(personalAjeno).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valido))
				.andExpect(status().isForbidden());
		mvc.perform(put(ruta, linea).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valido))
				.andExpect(status().isForbidden());
		mvc.perform(put(ruta, linea).with(operador).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valido))
				.andExpect(status().isOk());

		String repetidos = requisitoCapacitacion(capacitacion, 1) + "," + requisitoCapacitacion(capacitacion, 2);
		for (String datos : new String[]{cuerpo.formatted(repetidos), cuerpo.formatted(requisitoCapacitacion(capacitacion, 0)),
				cuerpo.formatted(requisitoCapacitacion(inactiva, 1)), valido.replace("\"dotacionMinima\":2", "\"dotacionMinima\":-1")}) {
			mvc.perform(put(ruta, linea).with(operador).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
					.andExpect(status().isBadRequest());
		}
		mvc.perform(put(ruta, linea).with(operador).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content(cuerpo.formatted(requisitoCapacitacion(UUID.randomUUID().toString(), 1))))
				.andExpect(status().isNotFound());
		enviarAlta("capacitaciones-requeridas-linea", requisitoLinea(linea, capacitacion, 1), operador)
				.andExpect(status().isConflict());
		enviarAlta("capacitaciones-requeridas-linea", requisitoLinea(linea, capacitacion, 0), operador)
				.andExpect(status().isBadRequest());
		enviarAlta("lineas", """
				{"nombre":"Dotación inválida","areaId":"%s","dotacionMinima":-1}
				""".formatted(areaPruebas), operador).andExpect(status().isBadRequest());
		mvc.perform(get(ruta, linea).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.dotacionMinima").value(2))
				.andExpect(jsonPath("$.capacitaciones.length()").value(1))
				.andExpect(jsonPath("$.capacitaciones[0].capacitacionId").value(capacitacion));

		String ordenPropia = guardarOrdenProgramada(linea);
		String tareaPropia = alta("operaciones-orden", """
				{"ordenId":"%s","secuencia":1}
				""".formatted(ordenPropia)).path("id").asText();
		mvc.perform(get("/api/v1/operaciones-orden/{id}/requisitos-personal", tareaPropia).with(personalAjeno))
				.andExpect(status().isNotFound());
		UUID ordenSinLinea = UUID.randomUUID();
		UUID tareaSinLinea = UUID.randomUUID();
		jdbc.update("INSERT INTO ordenes_produccion (id, area_id) VALUES (?, ?)", ordenSinLinea,
				UUID.fromString(areaPruebas));
		jdbc.update("INSERT INTO operaciones_orden (id, orden_id) VALUES (?, ?)", tareaSinLinea, ordenSinLinea);
		mvc.perform(get("/api/v1/operaciones-orden/{id}/requisitos-personal", tareaSinLinea).with(supervisor))
				.andExpect(status().isNotFound());
	}

	@Test
	void evitaDuplicarUnaCapacitacionRequeridaConAltasSimultaneas() throws Exception {
		String linea = altaLineaPersonal("Línea de requisitos simultáneos");
		String capacitacion = altaCapacitacionPersonal("REQ-SIMULTANEA", true);
		String cuerpo = requisitoLinea(linea, capacitacion, 1);
		CyclicBarrier barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<Integer> registrar = () -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarAlta("capacitaciones-requeridas-linea", cuerpo, user("operador"))
						.andReturn().getResponse().getStatus();
			};
			var primero = ejecutor.submit(registrar);
			var segundo = ejecutor.submit(registrar);
			assertThat(new int[]{primero.get(15, TimeUnit.SECONDS), segundo.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(201, 409);
		}
		mvc.perform(get("/api/v1/lineas/{id}/requisitos-personal", linea).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.capacitaciones.length()").value(1));
	}

	@Test
	void consultaDisponibilidadConSolapamientosYVigenciaEnLaZonaDePlanta() throws Exception {
		String persona = altaPersona("CI-DISP-AGREGADA", "Sonia", true);
		String turno = alta("turnos", """
				{"nombre":"Guardia nocturna","inicio":"22:00:00","fin":"06:00:00"}
				""").path("id").asText();
		String periodoTurno = alta("periodos-personal", agregarCampo(periodoPersona(persona, "TURNO",
				"2026-12-02T02:00:00Z", "2026-12-02T10:00:00Z"), "turnoId", turno)).path("id").asText();
		String ausencia = alta("periodos-personal", periodoPersona(persona, "AUSENCIA",
				"2026-12-02T05:30:00Z", "2026-12-02T06:20:00Z")).path("id").asText();
		String disponible = alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD",
				"2026-12-02T08:20:00Z", "2026-12-02T09:30:00Z")).path("id").asText();
		alta("periodos-personal", periodoPersona(persona, "AUSENCIA", "2026-12-02T02:00:00Z", "2026-12-02T03:00:00Z"));
		alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD", "2026-12-02T09:00:00Z", "2026-12-02T10:00:00Z"));

		String linea = altaLineaPersonal("Línea de disponibilidad");
		UUID asignacion = guardarAsignacionDePrueba(persona, linea, null, "2026-12-02T04:00:00Z", "2026-12-02T05:00:00Z");
		guardarAsignacionDePrueba(persona, linea, null, "2026-12-02T02:00:00Z", "2026-12-02T03:00:00Z");
		guardarAsignacionDePrueba(persona, linea, null, "2026-12-02T09:00:00Z", "2026-12-02T10:00:00Z");
		String areaAjena = altaArea("Área ajena de disponibilidad");
		UUID lineaAjena = UUID.randomUUID();
		UUID tareaAjena = UUID.randomUUID();
		jdbc.update("INSERT INTO lineas (id, area_id) VALUES (?, ?)", lineaAjena, UUID.fromString(areaAjena));
		UUID ordenAjena = UUID.fromString(guardarOrdenProgramada(lineaAjena.toString()));
		jdbc.update("INSERT INTO operaciones_orden (id, orden_id) VALUES (?, ?)", tareaAjena, ordenAjena);
		guardarAsignacionDePrueba(persona, linea, tareaAjena, "2026-12-02T04:00:00Z", "2026-12-02T05:00:00Z");

		String vigente = altaCapacitacionPersonal("DISP-VIGENTE", true);
		String venceDurante = altaCapacitacionPersonal("DISP-VENCE-DURANTE", true);
		String vencida = altaCapacitacionPersonal("DISP-VENCIDA", true);
		String posterior = altaCapacitacionPersonal("DISP-POSTERIOR", true);
		String inactiva = altaCapacitacionPersonal("DISP-INACTIVA", false);
		String sinDatos = altaCapacitacionPersonal("DISP-SIN-DATOS", true);
		altaVigenciaPersonal(persona, vigente, "2026-12-01", null);
		altaVigenciaPersonal(persona, venceDurante, "2026-11-01", "2026-12-01");
		altaVigenciaPersonal(persona, vencida, "2026-11-01", "2026-11-30");
		altaVigenciaPersonal(persona, posterior, "2026-12-02", null);
		altaVigenciaPersonal(persona, inactiva, "2026-11-01", null);
		jdbc.update("INSERT INTO persona_capacitaciones (id, persona_id, capacitacion_id) VALUES (?, ?, ?)",
				UUID.randomUUID(), UUID.fromString(persona), UUID.fromString(sinDatos));

		RequestPostProcessor supervisor = usuarioDeArea("supervisor-disponibilidad", areaPruebas, "SUPERVISION_PRODUCCION");
		JsonNode respuesta = deserializar(mvc.perform(get("/api/v1/personas/{id}/disponibilidad", persona).with(supervisor)
						.param("desde", "2026-12-02T03:00:00Z").param("hasta", "2026-12-02T09:00:00Z"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.persona.id").value(persona))
				.andExpect(jsonPath("$.zonaHoraria").value("America/La_Paz"))
				.andExpect(jsonPath("$.desde").value("2026-12-02T03:00:00Z"))
				.andExpect(jsonPath("$.hasta").value("2026-12-02T09:00:00Z"))
				.andExpect(jsonPath("$.asignaciones.length()").value(1))
				.andExpect(jsonPath("$.asignaciones[0].id").value(asignacion.toString())));
		var periodos = StreamSupport.stream(respuesta.path("periodos").spliterator(), false)
				.collect(Collectors.toMap(periodo -> periodo.path("id").asText(), periodo -> periodo));
		assertThat(periodos.keySet()).containsExactlyInAnyOrder(periodoTurno, ausencia, disponible);
		assertThat(periodos.get(periodoTurno).path("turno").path("id").asText()).isEqualTo(turno);
		assertThat(periodos.get(periodoTurno).path("turno").path("nombre").asText()).isEqualTo("Guardia nocturna");
		assertThat(periodos.get(ausencia).path("tipo").asText()).isEqualTo("AUSENCIA");
		assertThat(periodos.get(disponible).path("fin").asText()).isEqualTo("2026-12-02T09:30:00Z");
		assertThat(estadosCapacitacion(respuesta)).containsExactlyInAnyOrderEntriesOf(Map.of(
				vigente, "VIGENTE", venceDurante, "VENCE_DURANTE_INTERVALO", vencida, "VENCIDA",
				posterior, "NO_VIGENTE_AL_INICIO", inactiva, "INACTIVA", sinDatos, "SIN_DATOS"));

		JsonNode hastaMedianoche = deserializar(mvc.perform(get("/api/v1/personas/{id}/disponibilidad", persona).with(supervisor)
						.param("desde", "2026-12-02T03:00:00Z").param("hasta", "2026-12-02T04:00:00Z"))
				.andExpect(status().isOk()));
		assertThat(estadosCapacitacion(hastaMedianoche)).containsEntry(venceDurante, "VIGENTE");
	}

	@Test
	void exigeAreaRolEIntervaloParaConsultarDisponibilidad() throws Exception {
		String persona = altaPersona("CI-DISP-PERMISOS", "Cora", true);
		String externa = altaArea("Área externa de consulta personal");
		RequestPostProcessor personalAjeno = usuarioDeArea("personal-disponibilidad-externo", externa, "PERSONAL");
		RequestPostProcessor sinRol = usuarioDeArea("operacion-sin-permiso-personal", areaPruebas, "OPERACION");
		String ruta = "/api/v1/personas/{id}/disponibilidad";
		String desde = "2026-12-02T03:00:00Z";
		String hasta = "2026-12-02T09:00:00Z";

		mvc.perform(get(ruta, persona).param("desde", desde).param("hasta", hasta).accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isUnauthorized());
		mvc.perform(get(ruta, persona).param("desde", desde).param("hasta", hasta).with(personalAjeno))
				.andExpect(status().isNotFound());
		mvc.perform(get(ruta, persona).param("desde", desde).param("hasta", hasta).with(sinRol))
				.andExpect(status().isForbidden());
		mvc.perform(get(ruta, persona).param("desde", desde).param("hasta", desde).with(user("operador")))
				.andExpect(status().isBadRequest());
		mvc.perform(get(ruta, persona).param("desde", desde).with(user("operador")))
				.andExpect(status().isBadRequest());
	}

	private String altaLineaPersonal(String nombre) throws Exception {
		return alta("lineas", """
				{"nombre":"%s","areaId":"%s","activo":true}
				""".formatted(nombre, areaPruebas)).path("id").asText();
	}

	private String altaCapacitacionPersonal(String codigo, boolean activa) throws Exception {
		return alta("capacitaciones", """
				{"codigo":"%s","nombre":"Capacitación de prueba","activo":%b}
				""".formatted(codigo, activa)).path("id").asText();
	}

	private static String requisitoLinea(String linea, String capacitacion, int cantidad) {
		return agregarCampo(requisitoCapacitacion(capacitacion, cantidad), "lineaId", linea);
	}

	private static String requisitoCapacitacion(String capacitacion, int cantidad) {
		return """
				{"capacitacionId":"%s","cantidadPersonas":%d}
				""".formatted(capacitacion, cantidad).strip();
	}

	private static String periodoPersona(String persona, String tipo, String inicio, String fin) {
		return """
				{"personaId":"%s","tipo":"%s","inicio":"%s","fin":"%s"}
				""".formatted(persona, tipo, inicio, fin);
	}

	private UUID guardarAsignacionDePrueba(String persona, String linea, UUID tarea, String inicio, String fin) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO asignaciones_personal (id, persona_id, linea_id, operacion_orden_id, inicio, fin)
				VALUES (?, ?, ?, ?, ?, ?)
				""", id, UUID.fromString(persona), UUID.fromString(linea), tarea,
				Timestamp.from(Instant.parse(inicio)), Timestamp.from(Instant.parse(fin)));
		return id;
	}

	private void altaVigenciaPersonal(String persona, String capacitacion, String obtenidaEn, String venceEn) throws Exception {
		String datos = """
				{"personaId":"%s","capacitacionId":"%s","obtenidaEn":"%s"}
				""".formatted(persona, capacitacion, obtenidaEn);
		alta("persona-capacitaciones", venceEn == null ? datos : agregarCampo(datos, "venceEn", venceEn));
	}

	private static Map<String, String> estadosCapacitacion(JsonNode respuesta) {
		return StreamSupport.stream(respuesta.path("capacitaciones").spliterator(), false)
				.collect(Collectors.toMap(capacitacion -> capacitacion.path("capacitacionId").asText(),
						capacitacion -> capacitacion.path("estado").asText()));
	}

	@Test
	void evaluaDotacionSimultaneaYRespetaLosBordesDelHorario() throws Exception {
		String persona = altaPersona("CI-CONFLICTO-TRAMOS", "Laura", true);
		String companero = altaPersona("CI-CONFLICTO-COMPANERO", "Claudio", true);
		String linea = altaLineaPersonal("Línea con dotación parcial");
		mvc.perform(put("/api/v1/lineas/{id}/requisitos-personal", linea).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"dotacionMinima":2,"capacitaciones":[]}
								""")).andExpect(status().isOk());
		alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD",
				"2026-12-02T08:00:00Z", "2026-12-02T09:00:00Z"));
		alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD",
				"2026-12-02T09:00:00Z", "2026-12-02T10:00:00Z"));
		alta("periodos-personal", periodoPersona(companero, "DISPONIBILIDAD",
				"2026-12-02T08:00:00Z", "2026-12-02T09:30:00Z"));
		guardarAsignacionDePrueba(persona, linea, null, "2026-12-02T07:00:00Z", "2026-12-02T08:00:00Z");
		guardarAsignacionDePrueba(companero, linea, null, "2026-12-02T08:00:00Z", "2026-12-02T10:00:00Z");
		guardarAsignacionDePrueba(companero, linea, null, "2026-12-02T08:30:00Z", "2026-12-02T09:00:00Z");

		enviarAlta("asignaciones-personal/conflictos", propuestaAsignacion(persona, linea,
						"2026-12-02T08:00:00Z", "2026-12-02T10:00:00Z"), user("operador"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.puedeGuardar").value(true))
				.andExpect(jsonPath("$.bloqueos").isEmpty())
				.andExpect(jsonPath("$.advertencias[0].codigo").value("DOTACION_INSUFICIENTE"))
				.andExpect(jsonPath("$.advertencias[0].cubiertos").value(1));
	}

	@Test
	void detectaAusenciaParcialYAsignacionAjenaSinRevelarSuDestino() throws Exception {
		String persona = altaPersona("CI-CONFLICTO-AUSENCIA", "Nadia", true);
		String linea = altaLineaPersonal("Línea para verificar conflictos");
		String externa = altaArea("Área ajena de asignaciones");
		UUID lineaAjena = UUID.randomUUID();
		jdbc.update("INSERT INTO lineas (id, area_id) VALUES (?, ?)", lineaAjena, UUID.fromString(externa));
		UUID asignacionAjena = guardarAsignacionDePrueba(persona, lineaAjena.toString(), null,
				"2026-12-02T08:45:00Z", "2026-12-02T09:30:00Z");
		alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD",
				"2026-12-02T08:00:00Z", "2026-12-02T09:00:00Z"));
		alta("periodos-personal", periodoPersona(persona, "AUSENCIA",
				"2026-12-02T09:30:00Z", "2026-12-02T10:30:00Z"));

		String propuesta = propuestaAsignacion(persona, linea, "2026-12-02T08:00:00Z", "2026-12-02T10:00:00Z");
		var respuesta = deserializar(enviarAlta("asignaciones-personal/conflictos", propuesta, user("operador"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.puedeGuardar").value(false)));
		assertThat(codigosAsignacion(respuesta.path("bloqueos")))
				.containsExactlyInAnyOrder("ASIGNACION_SOLAPADA", "AUSENCIA", "HORARIO_INCOMPATIBLE");
		assertThat(respuesta.toString()).doesNotContain(asignacionAjena.toString(), lineaAjena.toString());
		RequestPostProcessor fueraDeArea = usuarioDeArea("supervisor-conflictos-ajeno", externa,
				"SUPERVISION_PRODUCCION");
		enviarAlta("asignaciones-personal/conflictos", propuesta, fueraDeArea).andExpect(status().isForbidden());
		enviarAlta("asignaciones-personal/conflictos", propuesta.replace("10:00:00Z", "08:00:00Z"), user("operador"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void detectaCapacitacionesVencidasYFaltantesYReconoceRenovacionesContinuas() throws Exception {
		String persona = altaPersona("CI-CONFLICTO-VIGENCIA", "Daniel", true);
		String linea = altaLineaPersonal("Línea con certificaciones");
		String vencida = altaCapacitacionPersonal("ASIG-VENCE", true);
		String faltante = altaCapacitacionPersonal("ASIG-FALTA", true);
		mvc.perform(put("/api/v1/lineas/{id}/requisitos-personal", linea).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"dotacionMinima":1,"capacitaciones":[%s,%s]}
								""".formatted(requisitoCapacitacion(vencida, 2), requisitoCapacitacion(faltante, 1))))
				.andExpect(status().isOk());
		alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD",
				"2026-12-02T03:00:00Z", "2026-12-02T05:00:00Z"));
		altaVigenciaPersonal(persona, vencida, "2026-11-01", "2026-12-01");
		String datos = propuestaAsignacion(persona, linea, "2026-12-02T03:00:00Z", "2026-12-02T05:00:00Z");
		var bloqueada = deserializar(enviarAlta("asignaciones-personal/conflictos", datos, user("operador"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.puedeGuardar").value(false)));
		assertThat(codigosAsignacion(bloqueada.path("bloqueos")))
				.containsExactlyInAnyOrder("CAPACITACION_FALTANTE", "CAPACITACION_VENCIDA");

		altaVigenciaPersonal(persona, vencida, "2026-12-02", null);
		altaVigenciaPersonal(persona, faltante, "2026-11-01", null);
		enviarAlta("asignaciones-personal/conflictos", datos, user("operador")).andExpect(status().isOk())
				.andExpect(jsonPath("$.puedeGuardar").value(true))
				.andExpect(jsonPath("$.advertencias[0].codigo").value("COBERTURA_CAPACITACION_INSUFICIENTE"))
				.andExpect(jsonPath("$.advertencias[0].cubiertos").value(1));
	}

	@Test
	void cuentaLaDotacionDeLaLineaAunqueElEquipoIncluyaOtraArea() throws Exception {
		String persona = altaPersona("CI-DOTACION-LOCAL", "Paula", true);
		String linea = altaLineaPersonal("Línea con equipo de dos áreas");
		String capacitacion = altaCapacitacionPersonal("CAP-DOTACION-DOS-AREAS", true);
		String externa = altaArea("Área de apoyo a la dotación");
		RequestPostProcessor personalExterno = usuarioDeArea("personal-dotacion-externo", externa, "PERSONAL");
		String companero = altaComo("personas", """
				{"identificacion":"CI-DOTACION-EXTERNA","nombre":"Sergio","activo":true,"areaId":"%s"}
				""".formatted(externa), personalExterno).path("id").asText();
		altaComo("persona-capacitaciones", """
				{"personaId":"%s","capacitacionId":"%s","obtenidaEn":"2026-11-01"}
				""".formatted(companero, capacitacion), personalExterno);
		mvc.perform(put("/api/v1/lineas/{id}/requisitos-personal", linea).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"dotacionMinima":2,"capacitaciones":[%s]}
								""".formatted(requisitoCapacitacion(capacitacion, 1))))
				.andExpect(status().isOk());
		String inicio = "2026-12-02T08:00:00Z";
		String fin = "2026-12-02T10:00:00Z";
		alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD", inicio, fin));
		altaComo("periodos-personal", periodoPersona(companero, "DISPONIBILIDAD", inicio, fin), personalExterno);
		UUID existente = guardarAsignacionDePrueba(companero, linea, null, inicio, fin);
		mvc.perform(get("/api/v1/asignaciones-personal/{id}", existente).with(user("operador")))
				.andExpect(status().isNotFound());

		String propuesta = propuestaAsignacion(persona, linea, inicio, fin);
		enviarAlta("asignaciones-personal/conflictos", propuesta, user("operador"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.puedeGuardar").value(true))
				.andExpect(jsonPath("$.bloqueos").isEmpty())
				.andExpect(jsonPath("$.advertencias").isEmpty());
		enviarAlta("asignaciones-personal", propuesta, user("operador")).andExpect(status().isCreated());
	}

	@Test
	void detectaYReparaRequisitosHistoricosInvalidos() throws Exception {
		String duplicados = altaLineaPersonal("Línea histórica con requisitos duplicados");
		String sinCantidad = altaLineaPersonal("Línea histórica con cantidad nula");
		String dotacionNegativa = altaLineaPersonal("Línea histórica con dotación negativa");
		String capacitacion = altaCapacitacionPersonal("CAP-REQUISITO-HISTORICO", true);
		UUID capacitacionId = UUID.fromString(capacitacion);
		jdbc.update("""
				INSERT INTO capacitaciones_requeridas_linea (id, linea_id, capacitacion_id, cantidad_personas)
				VALUES (?, ?, ?, 1), (?, ?, ?, 2), (?, ?, ?, NULL), (?, ?, ?, 1)
				""", UUID.randomUUID(), UUID.fromString(duplicados), capacitacionId,
				UUID.randomUUID(), UUID.fromString(duplicados), capacitacionId,
				UUID.randomUUID(), UUID.fromString(sinCantidad), capacitacionId,
				UUID.randomUUID(), UUID.fromString(dotacionNegativa), capacitacionId);
		jdbc.update("UPDATE lineas SET dotacion_minima = -1 WHERE id = ?", UUID.fromString(dotacionNegativa));

		String persona = altaPersona("CI-REQUISITOS-HISTORICOS", "Lidia", true);
		String inicio = "2026-12-02T08:00:00Z";
		String fin = "2026-12-02T10:00:00Z";
		alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD", inicio, fin));
		altaVigenciaPersonal(persona, capacitacion, "2026-11-01", null);
		String ruta = "/api/v1/lineas/{id}/requisitos-personal";
		String requisitosValidos = """
				{"dotacionMinima":1,"capacitaciones":[%s]}
				""".formatted(requisitoCapacitacion(capacitacion, 1));
		var operador = user("operador");
		for (String linea : List.of(duplicados, sinCantidad, dotacionNegativa)) {
			String propuesta = propuestaAsignacion(persona, linea, inicio, fin);
			mvc.perform(get(ruta, linea).with(operador)).andExpect(status().isConflict());
			enviarAlta("asignaciones-personal/conflictos", propuesta, operador).andExpect(status().isConflict());
			enviarAlta("asignaciones-personal", propuesta, operador).andExpect(status().isConflict());

			mvc.perform(put(ruta, linea).with(operador).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(requisitosValidos)).andExpect(status().isOk());
			mvc.perform(get(ruta, linea).with(operador)).andExpect(status().isOk())
					.andExpect(jsonPath("$.dotacionMinima").value(1))
					.andExpect(jsonPath("$.capacitaciones.length()").value(1))
					.andExpect(jsonPath("$.capacitaciones[0].capacitacionId").value(capacitacion))
					.andExpect(jsonPath("$.capacitaciones[0].cantidadPersonas").value(1));
			enviarAlta("asignaciones-personal/conflictos", propuesta, operador).andExpect(status().isOk())
					.andExpect(jsonPath("$.puedeGuardar").value(true));
		}
		enviarAlta("asignaciones-personal", propuestaAsignacion(persona, duplicados, inicio, fin), operador)
				.andExpect(status().isCreated());
	}

	@Test
	void descuentaLaAusenciaDelEquipoDeLaDotacionYLaCoberturaDeCapacitacion() throws Exception {
		String candidata = altaPersona("CI-CANDIDATA-SIN-CUPO", "Marta", true);
		String titular = altaPersona("CI-CERTIFICADO-AUSENTE", "Sonia", true);
		String linea = altaLineaPersonal("Línea con ausencia de persona acreditada");
		String capacitacion = altaCapacitacionPersonal("CAP-AUSENCIA-EQUIPO", true);
		var operador = user("operador");
		String inicio = "2026-12-02T08:00:00Z";
		String ausenciaDesde = "2026-12-02T09:00:00Z";
		String ausenciaHasta = "2026-12-02T09:30:00Z";
		String fin = "2026-12-02T10:00:00Z";
		for (String persona : List.of(candidata, titular)) {
			alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD", inicio, fin));
		}
		altaVigenciaPersonal(titular, capacitacion, "2026-11-01", null);
		mvc.perform(put("/api/v1/lineas/{id}/requisitos-personal", linea).with(operador).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"dotacionMinima":2,"capacitaciones":[%s]}
						""".formatted(requisitoCapacitacion(capacitacion, 1))))
				.andExpect(status().isOk());
		alta("asignaciones-personal", propuestaAsignacion(titular, linea, inicio, fin));
		String propuesta = propuestaAsignacion(candidata, linea, inicio, fin);
		enviarAlta("asignaciones-personal/conflictos", propuesta, operador).andExpect(status().isOk())
				.andExpect(jsonPath("$.puedeGuardar").value(true));

		alta("periodos-personal", periodoPersona(titular, "AUSENCIA", ausenciaDesde, ausenciaHasta));
		enviarAlta("asignaciones-personal/conflictos", propuesta, operador).andExpect(status().isOk())
				.andExpect(jsonPath("$.puedeGuardar").value(false))
				.andExpect(jsonPath("$.bloqueos[0].codigo").value("CAPACITACION_FALTANTE"))
				.andExpect(jsonPath("$.bloqueos[0].cubiertos").value(0))
				.andExpect(jsonPath("$.advertencias[0].codigo").value("DOTACION_INSUFICIENTE"))
				.andExpect(jsonPath("$.advertencias[0].cubiertos").value(1));
		enviarAlta("asignaciones-personal", propuesta, operador).andExpect(status().isConflict())
				.andExpect(jsonPath("$.bloqueos[0].codigo").value("CAPACITACION_FALTANTE"));
		for (String disponible : List.of(propuestaAsignacion(candidata, linea, inicio, ausenciaDesde),
				propuestaAsignacion(candidata, linea, ausenciaHasta, fin))) {
			enviarAlta("asignaciones-personal/conflictos", disponible, operador).andExpect(status().isOk())
					.andExpect(jsonPath("$.puedeGuardar").value(true))
					.andExpect(jsonPath("$.advertencias").isEmpty());
		}
	}

	@Test
	void aplicaLaCoberturaDeLaTareaALaLineaActualCuandoSeTrasladaSuOrden() throws Exception {
		String area = altaArea("Área para orden trasladada");
		String cuenta = altaUsuario("operador-traslado-cobertura", area, true);
		for (String rol : List.of("RESPONSABLE_MANTENIMIENTO", "SUPERVISION_PRODUCCION", "PERSONAL")) {
			asignarRol(cuenta, rol);
		}
		var operador = user("operador-traslado-cobertura");
		String datosLinea = """
				{"nombre":"%s","areaId":"%s","activo":true}
				""";
		String origen = altaComo("lineas", datosLinea.formatted("Origen de la tarea", area), operador).path("id").asText();
		String destino = altaComo("lineas", datosLinea.formatted("Destino de la tarea", area), operador).path("id").asText();
		String datosPersona = """
				{"identificacion":"%s","nombre":"%s","activo":true,"areaId":"%s"}
				""";
		String titular = altaComo("personas", datosPersona.formatted("CI-TRASLADO-TITULAR", "Hilda", area), operador)
				.path("id").asText();
		String candidata = altaComo("personas", datosPersona.formatted("CI-TRASLADO-CANDIDATA", "Sandra", area), operador)
				.path("id").asText();
		String capacitacion = altaCapacitacionPersonal("CAP-TRASLADO-TAREA", true);
		altaComo("persona-capacitaciones", """
				{"personaId":"%s","capacitacionId":"%s","obtenidaEn":"2026-11-01"}
				""".formatted(titular, capacitacion), operador);
		for (String linea : List.of(origen, destino)) {
			mvc.perform(put("/api/v1/lineas/{id}/requisitos-personal", linea).with(operador).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content("""
							{"dotacionMinima":2,"capacitaciones":[%s]}
							""".formatted(requisitoCapacitacion(capacitacion, 1))))
					.andExpect(status().isOk());
		}
		String orden = guardarOrdenConLinea(origen, "BORRADOR");
		String tarea = altaComo("operaciones-orden", """
				{"ordenId":"%s","secuencia":1}
				""".formatted(orden), operador).path("id").asText();
		String inicio = "2026-12-02T08:00:00Z";
		String fin = "2026-12-02T10:00:00Z";
		for (String persona : List.of(titular, candidata)) {
			altaComo("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD", inicio, fin), operador);
		}
		altaComo("asignaciones-personal", agregarCampo(propuestaAsignacion(titular, origen, inicio, fin),
				"operacionOrdenId", tarea), operador);
		String propuestaOrigen = propuestaAsignacion(candidata, origen, inicio, fin);
		enviarAlta("asignaciones-personal/conflictos", propuestaOrigen, operador).andExpect(status().isOk())
				.andExpect(jsonPath("$.puedeGuardar").value(true));

		mvc.perform(put("/api/v1/ordenes-produccion/{id}", orden).with(operador).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datosTrasladoOrden(destino)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.lineaId").value(destino));
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", orden).with(operador).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.lineaId").value(destino));
		enviarAlta("asignaciones-personal/conflictos", propuestaOrigen, operador).andExpect(status().isOk())
				.andExpect(jsonPath("$.puedeGuardar").value(false))
				.andExpect(jsonPath("$.bloqueos[0].codigo").value("CAPACITACION_FALTANTE"));
		enviarAlta("asignaciones-personal", propuestaOrigen, operador).andExpect(status().isConflict());
		enviarAlta("asignaciones-personal", propuestaAsignacion(candidata, destino, inicio, fin), operador)
				.andExpect(status().isCreated()).andExpect(jsonPath("$.advertencias").isEmpty());
	}

	@Test
	void registraTareaConResponsableAutenticadoYDevuelveAdvertencias() throws Exception {
		String persona = altaPersona("CI-REGISTRO-TAREA", "Elena", true);
		String linea = altaLineaPersonal("Línea de registro por tarea");
		String orden = guardarOrdenProgramada(linea);
		String tarea = alta("operaciones-orden", """
				{"ordenId":"%s","secuencia":1}
				""".formatted(orden)).path("id").asText();
		mvc.perform(put("/api/v1/lineas/{id}/requisitos-personal", linea).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"dotacionMinima":2,"capacitaciones":[]}
								""")).andExpect(status().isOk());
		String inicio = "2026-12-03T08:00:00Z";
		String fin = "2026-12-03T10:00:00Z";
		alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD", inicio, fin));
		RequestPostProcessor supervisor = usuarioDeArea("supervisor-registro-personal", areaPruebas, "SUPERVISION_PRODUCCION");
		String responsable = usuarios.findTop2ByReferenciaAutenticacion("supervisor-registro-personal").getFirst()
				.getId().toString();
		String propuesta = """
				{"personaId":"%s","operacionOrdenId":"%s","inicio":"%s","fin":"%s","responsableId":"%s"}
				""".formatted(persona, tarea, inicio, fin, UUID.randomUUID());

		enviarAlta("asignaciones-personal", agregarCampo(propuesta, "lineaId", UUID.randomUUID().toString()), supervisor)
				.andExpect(status().isBadRequest());
		var resultado = enviarAlta("asignaciones-personal", propuesta, supervisor)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.asignacion.personaId").value(persona))
				.andExpect(jsonPath("$.asignacion.lineaId").value(linea))
				.andExpect(jsonPath("$.asignacion.operacionOrdenId").value(tarea))
				.andExpect(jsonPath("$.asignacion.responsableId").value(responsable))
				.andExpect(jsonPath("$.asignacion.inicio").value(inicio))
				.andExpect(jsonPath("$.asignacion.fin").value(fin))
				.andExpect(jsonPath("$.advertencias[0].codigo").value("DOTACION_INSUFICIENTE"));
		String id = deserializar(resultado).path("asignacion").path("id").asText();
		String ruta = "/api/v1/asignaciones-personal/" + id;
		resultado.andExpect(header().string("Location", "http://localhost" + ruta));
		mvc.perform(get(ruta).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.responsableId").value(responsable));
		mvc.perform(put(ruta).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(propuesta)).andExpect(status().isForbidden());
		mvc.perform(delete(ruta).with(supervisor).with(csrf())).andExpect(status().isForbidden());
	}

	@Test
	void revalidaAlGuardarYLimitaElRegistroPorRolYArea() throws Exception {
		String persona = altaPersona("CI-REVALIDA-ASIGNACION", "Ana", true);
		String linea = altaLineaPersonal("Línea para revalidación");
		String inicio = "2026-12-04T08:00:00Z";
		String fin = "2026-12-04T10:00:00Z";
		String propuesta = propuestaAsignacion(persona, linea, inicio, fin);
		alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD", inicio, fin));
		RequestPostProcessor personal = usuarioDeArea("personal-sin-registro", areaPruebas, "PERSONAL");
		RequestPostProcessor supervisorAjeno = usuarioDeArea("supervisor-registro-ajeno",
				altaArea("Área ajena al registro"), "SUPERVISION_PRODUCCION");
		enviarAlta("asignaciones-personal/conflictos", propuesta, personal).andExpect(status().isOk())
				.andExpect(jsonPath("$.puedeGuardar").value(true));
		enviarAlta("asignaciones-personal", propuesta, personal).andExpect(status().isForbidden());
		enviarAlta("asignaciones-personal", propuesta, supervisorAjeno).andExpect(status().isForbidden());

		alta("periodos-personal", periodoPersona(persona, "AUSENCIA", "2026-12-04T09:30:00Z", fin));
		enviarAlta("asignaciones-personal", propuesta, user("operador"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.puedeGuardar").value(false))
				.andExpect(jsonPath("$.bloqueos[0].codigo").value("AUSENCIA"));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM asignaciones_personal WHERE persona_id = ?",
				Long.class, UUID.fromString(persona))).isZero();
	}

	@Test
	void evitaAsignacionesConcurrentesDeUnaPersonaALineasDiferentes() throws Exception {
		String persona = altaPersona("CI-ASIGNACION-CONCURRENTE", "Fabián", true);
		String primeraLinea = altaLineaPersonal("Primera línea concurrente");
		String segundaLinea = altaLineaPersonal("Segunda línea concurrente");
		String inicio = "2026-12-05T08:00:00Z";
		String fin = "2026-12-05T10:00:00Z";
		alta("periodos-personal", periodoPersona(persona, "DISPONIBILIDAD", inicio, fin));
		CyclicBarrier barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var solicitudes = ejecutor.invokeAll(List.of(primeraLinea, segundaLinea).stream()
					.<java.util.concurrent.Callable<ResultActions>>map(linea -> () -> {
						barrera.await(10, TimeUnit.SECONDS);
						return enviarAlta("asignaciones-personal", propuestaAsignacion(persona, linea, inicio, fin),
								user("operador"));
					}).toList(), 15, TimeUnit.SECONDS);
			var estados = new java.util.ArrayList<Integer>();
			for (var solicitud : solicitudes) {
				var resultado = solicitud.get();
				int estado = resultado.andReturn().getResponse().getStatus();
				estados.add(estado);
				if (estado == 409) {
					resultado.andExpect(jsonPath("$.bloqueos[0].codigo").value("ASIGNACION_SOLAPADA"));
				}
			}
			assertThat(estados).containsExactlyInAnyOrder(201, 409);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM asignaciones_personal WHERE persona_id = ?",
				Long.class, UUID.fromString(persona))).isEqualTo(1L);
	}

	private static String propuestaAsignacion(String persona, String linea, String inicio, String fin) {
		return """
				{"personaId":"%s","lineaId":"%s","inicio":"%s","fin":"%s"}
				""".formatted(persona, linea, inicio, fin);
	}

	private static List<String> codigosAsignacion(JsonNode hallazgos) {
		return StreamSupport.stream(hallazgos.spliterator(), false).map(hallazgo -> hallazgo.path("codigo").asText())
				.toList();
	}

	@Test
	void registraYActualizaDatosYEstadoDelProducto() throws Exception {
		String codigo = "PROD-" + UUID.randomUUID();
		String altaProducto = """
				{"codigo":"%s","nombre":"Pieza","unidad":"ud","activo":true}
				""".formatted(codigo);

		JsonNode producto = alta("productos", altaProducto);
		String id = producto.path("id").asText();
		assertThat(producto.path("activo").asBoolean()).isTrue();

		String bajaProducto = """
				{"codigo":"%s","nombre":"Pieza terminada","unidad":"ud","activo":false}
				""".formatted(codigo);

		mvc.perform(put("/api/v1/productos/{id}", id).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(bajaProducto))
				.andExpect(status().isOk());

		mvc.perform(get("/api/v1/productos/{id}", id).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.codigo").value(codigo))
				.andExpect(jsonPath("$.nombre").value("Pieza terminada"))
				.andExpect(jsonPath("$.unidad").value("ud"))
				.andExpect(jsonPath("$.activo").value(false));

		enviarAlta("productos", altaProducto, user("operador")).andExpect(status().isConflict());
	}

	@Test
	void rechazaDatosIncompletosEnAltaYActualizacionDelProducto() throws Exception {
		String codigo = "PROD-" + UUID.randomUUID();
		String altaProducto = """
				{"codigo":"%s","nombre":"Pieza","unidad":"ud","activo":true}
				""".formatted(codigo);
		String id = alta("productos", altaProducto).path("id").asText();

		for (String datosInvalidos : new String[]{
				altaProducto.replace(codigo, " "),
				altaProducto.replace("Pieza", " "),
				altaProducto.replace("ud", " "),
				altaProducto.replace("true", "null")
		}) {
			enviarAlta("productos", datosInvalidos, user("operador")).andExpect(status().isBadRequest());
			mvc.perform(put("/api/v1/productos/{id}", id).with(user("operador")).with(csrf())
							.contentType(MediaType.APPLICATION_JSON).content(datosInvalidos))
					.andExpect(status().isBadRequest());
		}

		mvc.perform(get("/api/v1/productos/{id}", id).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.codigo").value(codigo))
				.andExpect(jsonPath("$.nombre").value("Pieza"))
				.andExpect(jsonPath("$.unidad").value("ud"))
				.andExpect(jsonPath("$.activo").value(true));
	}

	@Test
	void conservaProveedoresYReferenciasAnterioresAlEditarYEliminarElVinculo() throws Exception {
		String articulo = alta("articulos", """
				{"codigo":"%s","nombre":"Chapa","categoria":"Materia prima","unidad":"kg"}
				""".formatted("HIST-ART-" + UUID.randomUUID())).path("id").asText();
		String datosProveedor = "{\"codigo\":\"%s\",\"nombre\":\"%s\"}";
		String original = alta("proveedores", datosProveedor.formatted("HIST-PROV-" + UUID.randomUUID(), "Aceros"))
				.path("id").asText();
		String reemplazo = alta("proveedores", datosProveedor.formatted("HIST-PROV-" + UUID.randomUUID(), "Metales"))
				.path("id").asText();
		String datosVinculo = "{\"articuloId\":\"%s\",\"proveedorId\":\"%s\",\"referencia\":\"%s\"}";
		String id = alta("articulo-proveedores", datosVinculo.formatted(articulo, original, "CH-001"))
				.path("id").asText();

		String ruta = "/api/v1/articulo-proveedores/{id}";
		mvc.perform(put(ruta, id).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(datosVinculo.formatted(articulo, UUID.randomUUID(), "INVALIDA")))
				.andExpect(status().isConflict());
		mvc.perform(put(ruta, id).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(datosVinculo.formatted(articulo, reemplazo, "CH-200")))
				.andExpect(status().isOk());
		mvc.perform(delete(ruta, id).with(user("operador")).with(csrf()))
				.andExpect(status().isNoContent());

		record Entrada(String accion, String proveedorAnterior, String referenciaAnterior,
					   String proveedorNuevo, String referenciaNueva) {}
		UUID actor = usuarios.findTop2ByReferenciaAutenticacion("operador").getFirst().getId();
		var historial = jdbc.query("""
				SELECT accion, valores_anteriores ->> 'proveedorId', valores_anteriores ->> 'referencia',
				       valores_nuevos ->> 'proveedorId', valores_nuevos ->> 'referencia'
				FROM auditoria_cambios
				WHERE entidad = 'articulo_proveedores' AND registro_id = ? AND usuario_id = ?
				  AND ocurrido_en IS NOT NULL
				  AND coalesce(valores_anteriores ->> 'articuloId', valores_nuevos ->> 'articuloId') = ?
				""", (fila, numero) -> new Entrada(fila.getString(1), fila.getString(2), fila.getString(3),
				fila.getString(4), fila.getString(5)), UUID.fromString(id), actor, articulo);
		assertThat(historial).containsExactlyInAnyOrder(
				new Entrada("CREAR", null, null, original, "CH-001"),
				new Entrada("ACTUALIZAR", original, "CH-001", reemplazo, "CH-200"),
				new Entrada("ELIMINAR", reemplazo, "CH-200", null, null));
	}

	@Test
	void editaYDesactivaArticulosYProveedoresSinPerderSuAsociacion() throws Exception {
		var articuloDatos = jsonMapper.createObjectNode().put("codigo", "ACT-ART-" + UUID.randomUUID())
				.put("nombre", "Chapa").put("categoria", "Materia prima").put("unidad", "kg")
				.put("requiereLote", true).put("activo", true);
		var proveedorDatos = jsonMapper.createObjectNode().put("codigo", "ACT-PROV-" + UUID.randomUUID())
				.put("nombre", "Aceros").put("activo", true);
		String articulo = alta("articulos", articuloDatos.toString()).path("id").asText();
		String proveedor = alta("proveedores", proveedorDatos.toString()).path("id").asText();
		String asociacion = alta("articulo-proveedores", """
				{"articuloId":"%s","proveedorId":"%s","referencia":"CH-001"}
				""".formatted(articulo, proveedor)).path("id").asText();

		articuloDatos.remove("requiereLote");
		record Caso(String recurso, String id, ObjectNode datos) {}
		for (var caso : List.of(new Caso("articulos", articulo, articuloDatos),
				new Caso("proveedores", proveedor, proveedorDatos))) {
			String ruta = "/api/v1/" + caso.recurso() + "/{id}";
			caso.datos().put("nombre", "Nombre actualizado");
			caso.datos().remove("activo");
			mvc.perform(put(ruta, caso.id()).with(user("operador")).with(csrf())
							.contentType(MediaType.APPLICATION_JSON).content(caso.datos().toString()))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.nombre").value("Nombre actualizado"))
					.andExpect(jsonPath("$.activo").value(true));

			caso.datos().put("activo", false);
			mvc.perform(put(ruta, caso.id()).with(user("operador")).with(csrf())
							.contentType(MediaType.APPLICATION_JSON).content(caso.datos().toString()))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.activo").value(false));

			caso.datos().remove("activo");
			mvc.perform(put(ruta, caso.id()).with(user("operador")).with(csrf())
							.contentType(MediaType.APPLICATION_JSON).content(caso.datos().toString()))
					.andExpect(status().isOk());
			mvc.perform(get(ruta, caso.id()).with(user("operador")))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.activo").value(false));

			assertThat(jdbc.queryForObject("""
					SELECT count(*) FROM auditoria_cambios
					WHERE entidad = ? AND registro_id = ? AND accion = 'ACTUALIZAR'
					  AND valores_anteriores ->> 'activo' = 'true' AND valores_nuevos ->> 'activo' = 'false'
					""", Long.class, caso.recurso(), UUID.fromString(caso.id()))).isEqualTo(1L);
		}

		mvc.perform(get("/api/v1/articulos/{id}", articulo).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.requiereLote").value(true));
		mvc.perform(get("/api/v1/articulo-proveedores/{id}", asociacion).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.articuloId").value(articulo))
				.andExpect(jsonPath("$.proveedorId").value(proveedor))
				.andExpect(jsonPath("$.referencia").value("CH-001"));
	}

	@Test
	void registraProveedorYLoAsociaConUnArticuloExistente() throws Exception {
		String codigo = "PROV-" + UUID.randomUUID();
		var inventario = user("operador");
		String datosProveedor = "{\"codigo\":\"%s\",\"nombre\":\"Aceros del Norte\"}".formatted(codigo);
		String proveedor = alta("proveedores", datosProveedor).path("id").asText();
		mvc.perform(get("/api/v1/proveedores/{id}", proveedor).with(inventario))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.codigo").value(codigo))
				.andExpect(jsonPath("$.nombre").value("Aceros del Norte"))
				.andExpect(jsonPath("$.activo").value(true));
		enviarAlta("proveedores", datosProveedor, inventario).andExpect(status().isConflict());
		enviarAlta("proveedores", "{\"nombre\":\"Aceros del Norte\"}", inventario).andExpect(status().isBadRequest());
		enviarAlta("proveedores", "{\"codigo\":\"%s-A\",\"nombre\":\" \"}".formatted(codigo), inventario)
				.andExpect(status().isBadRequest());

		String articulo = alta("articulos", """
				{"codigo":"%s","nombre":"Chapa","categoria":"Materia prima","unidad":"kg"}
				""".formatted("CHAPA-" + UUID.randomUUID())).path("id").asText();
		mvc.perform(get("/api/v1/articulos/{id}", articulo).with(inventario))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.activo").value(true))
				.andExpect(jsonPath("$.requiereLote").value(false));
		String datosAsociacion = """
				{"articuloId":"%s","proveedorId":"%s","referencia":"CH-001"}
				""";
		String asociacion = alta("articulo-proveedores", datosAsociacion.formatted(articulo, proveedor))
				.path("id").asText();
		enviarAlta("articulo-proveedores", datosAsociacion.formatted(articulo, proveedor), inventario)
				.andExpect(status().isConflict());

		String otraReferencia = datosAsociacion.formatted(articulo, proveedor).replace("CH-001", "CH-200");
		String otraAsociacion = alta("articulo-proveedores", otraReferencia).path("id").asText();
		mvc.perform(put("/api/v1/articulo-proveedores/{id}", otraAsociacion).with(inventario).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosAsociacion.formatted(articulo, proveedor)))
				.andExpect(status().isConflict());
		mvc.perform(get("/api/v1/articulo-proveedores/{id}", otraAsociacion).with(inventario))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.referencia").value("CH-200"));

		String sinReferencia = "{\"articuloId\":\"%s\",\"proveedorId\":\"%s\"}".formatted(articulo, proveedor);
		alta("articulo-proveedores", sinReferencia);
		enviarAlta("articulo-proveedores", sinReferencia, inventario).andExpect(status().isConflict());

		enviarAlta("articulo-proveedores", "{\"articuloId\":\"%s\"}".formatted(articulo), inventario)
				.andExpect(status().isBadRequest());
		enviarAlta("articulo-proveedores", "{\"proveedorId\":\"%s\"}".formatted(proveedor), inventario)
				.andExpect(status().isBadRequest());
		enviarAlta("articulo-proveedores", datosAsociacion.formatted(articulo, UUID.randomUUID()), inventario)
				.andExpect(status().isConflict());
		mvc.perform(put("/api/v1/articulo-proveedores/{id}", asociacion).with(inventario).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"articuloId\":\"%s\"}".formatted(articulo)))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/articulo-proveedores/{id}", asociacion).with(inventario))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.articuloId").value(articulo))
				.andExpect(jsonPath("$.proveedorId").value(proveedor))
				.andExpect(jsonPath("$.referencia").value("CH-001"));
	}

	@Test
	void registraArticuloConCategoriaYUnidadYRechazaDatosIncompletos() throws Exception {
		String codigo = "ART-" + UUID.randomUUID();
		String nombre = "Chapa de acero";
		String categoria = "Materia prima";
		String unidad = "kg";
		String datosArticulo = """
				{"codigo":"%s","nombre":"%s","categoria":"%s","unidad":"%s"}
				""";
		String datosValidos = datosArticulo.formatted(codigo, nombre, categoria, unidad);
		String id = alta("articulos", datosValidos).path("id").asText();

		enviarAlta("articulos", datosValidos, user("operador")).andExpect(status().isConflict());

		for (String datosInvalidos : new String[]{
				datosArticulo.formatted(" ", nombre, categoria, unidad),
				datosArticulo.formatted(codigo, " ", categoria, unidad),
				datosArticulo.formatted(codigo, nombre, " ", unidad),
				datosArticulo.formatted(codigo, nombre, categoria, " ")
		}) {
			enviarAlta("articulos", datosInvalidos, user("operador")).andExpect(status().isBadRequest());
			mvc.perform(put("/api/v1/articulos/{id}", id).with(user("operador")).with(csrf())
							.contentType(MediaType.APPLICATION_JSON).content(datosInvalidos))
					.andExpect(status().isBadRequest());
		}

		mvc.perform(get("/api/v1/articulos/{id}", id).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.codigo").value(codigo))
				.andExpect(jsonPath("$.nombre").value(nombre))
				.andExpect(jsonPath("$.categoria").value(categoria))
				.andExpect(jsonPath("$.unidad").value(unidad));
	}

	@Test
	void listaOperacionesEnSecuenciaPorVersionYRechazaPosicionesOcupadas() throws Exception {
		String version = alta("versiones-producto", "{\"version\":1}").path("id").asText();
		String otraVersion = alta("versiones-producto", "{\"version\":2}").path("id").asText();
		String datosOperacion = """
				{"versionId":"%s","nombre":"%s","secuencia":%d}
				""";
		String empaque = alta("operaciones-producto", datosOperacion.formatted(version, "Empaque", 2))
				.path("id").asText();
		alta("operaciones-producto", datosOperacion.formatted(version, "Corte", 1));
		alta("operaciones-producto", datosOperacion.formatted(otraVersion, "Moldeo", 1));

		enviarAlta("operaciones-producto", datosOperacion.formatted(version, "Revision", 1), user("operador"))
				.andExpect(status().isConflict());
		mvc.perform(put("/api/v1/operaciones-producto/{id}", empaque).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(datosOperacion.formatted(version, "Empaque", 1)))
				.andExpect(status().isConflict());

		mvc.perform(get("/api/v1/operaciones-producto").param("versionId", version).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[0].nombre").value("Corte"))
				.andExpect(jsonPath("$.content[0].secuencia").value(1))
				.andExpect(jsonPath("$.content[1].nombre").value("Empaque"))
				.andExpect(jsonPath("$.content[1].secuencia").value(2));
	}

	@Test
	void rechazaOperacionesSinVersionNombreOSecuenciaPositiva() throws Exception {
		String version = alta("versiones-producto", "{\"version\":1}").path("id").asText();
		String id = alta("operaciones-producto", """
				{"versionId":"%s","nombre":"Corte","secuencia":1}
				""".formatted(version)).path("id").asText();

		for (String datosInvalidos : new String[]{
				"{\"nombre\":\"Corte\",\"secuencia\":1}",
				"{\"versionId\":\"%s\",\"nombre\":\" \",\"secuencia\":1}".formatted(version),
				"{\"versionId\":\"%s\",\"nombre\":\"Corte\"}".formatted(version),
				"{\"versionId\":\"%s\",\"nombre\":\"Corte\",\"secuencia\":0}".formatted(version),
				"{\"versionId\":\"%s\",\"nombre\":\"Corte\",\"secuencia\":-1}".formatted(version)
		}) {
			enviarAlta("operaciones-producto", datosInvalidos, user("operador")).andExpect(status().isBadRequest());
			mvc.perform(put("/api/v1/operaciones-producto/{id}", id).with(user("operador")).with(csrf())
							.contentType(MediaType.APPLICATION_JSON).content(datosInvalidos))
					.andExpect(status().isBadRequest());
		}
	}

	@Test
	void registraMuestrasDeUnaOrdenSinLineaYConservaLasReglasDeLaInspeccion() throws Exception {
		String area = altaArea("Calidad de órdenes sin línea");
		String inspector = altaUsuario("inspector-muestras-orden", area, true);
		asignarRol(inspector, "CALIDAD");
		asignarRol(inspector, "SUPERVISION_PRODUCCION");
		var calidad = user("inspector-muestras-orden");
		String version = altaVersionParaOrden(true);
		String versionAjena = altaVersionParaOrden(true);
		var orden = altaComo("ordenes-produccion", datosAltaOrden(area, version), calidad);
		String ordenId = orden.path("id").asText();
		assertThat(orden.path("lineaId").isNull()).isTrue();
		String control = altaComo("controles-calidad", datosControlInspeccion("versionId", version), calidad)
				.path("id").asText();
		String controlAjeno = altaComo("controles-calidad", datosControlInspeccion("versionId", versionAjena), calidad)
				.path("id").asText();
		String datos = """
				{"ordenId":"%s","cantidadMuestras":2,"inspectorId":"%s","estado":"APROBADA",
				"realizadaEn":"2000-01-01T00:00:00Z"}
				""".formatted(ordenId, UUID.randomUUID());
		enviarAlta("inspecciones", datos.replace("cantidadMuestras\":2", "cantidadMuestras\":0"), calidad)
				.andExpect(status().isBadRequest());
		var inspeccion = altaComo("inspecciones", datos, calidad);
		String id = inspeccion.path("id").asText();
		String ruta = "inspecciones/" + id + "/muestras";
		assertThat(inspeccion.path("inspectorId").asText()).isEqualTo(inspector);
		assertThat(inspeccion.path("estado").asText()).isEqualTo("PENDIENTE");
		assertThat(Instant.parse(inspeccion.path("realizadaEn").asText())).isAfter(Instant.parse("2000-01-01T00:00:00Z"));

		var segunda = enviarAlta(ruta, "{\"numero\":2}", calidad).andExpect(status().isCreated());
		String muestra = deserializar(segunda).path("id").asText();
		segunda.andExpect(header().string("Location", "http://localhost/api/v1/" + ruta + "/" + muestra));
		enviarAlta(ruta, "{\"numero\":2}", calidad).andExpect(status().isConflict());
		enviarAlta(ruta, "{\"numero\":3}", calidad).andExpect(status().isBadRequest());
		mvc.perform(put("/api/v1/inspecciones/{id}", id).with(calidad).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datos.replace("cantidadMuestras\":2", "cantidadMuestras\":1")))
				.andExpect(status().isConflict());
		mvc.perform(put("/api/v1/controles-calidad/{id}", control).with(calidad).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datosControlInspeccion("versionId", version)
						.replace("\"mm\"", "\"cm\"").replace("1.125", "2").replace("true", "false")))
				.andExpect(status().isOk());
		String resultado = datosResultadoInspeccion(id, muestra, control, "mm");
		enviarAlta("resultados-inspeccion", datosResultadoInspeccion(id, muestra, control, "cm"), calidad)
				.andExpect(status().isBadRequest());
		enviarAlta("resultados-inspeccion", datosResultadoInspeccion(id, muestra, controlAjeno, "mm"), calidad)
				.andExpect(status().isBadRequest());
		String medicion = altaComo("resultados-inspeccion", resultado, calidad).path("id").asText();
		enviarAlta("resultados-inspeccion", resultado, calidad).andExpect(status().isConflict());

		mvc.perform(get("/api/v1/inspecciones/{id}", id).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.cantidadMuestras").value(2))
				.andExpect(jsonPath("$.muestrasRegistradas").value(1))
				.andExpect(jsonPath("$.controles.length()").value(1))
				.andExpect(jsonPath("$.controles[0].obligatorio").value(true))
				.andExpect(jsonPath("$.muestras[0].id").value(muestra))
				.andExpect(jsonPath("$.muestras[0].numero").value(2))
				.andExpect(jsonPath("$.muestras[0].resultados[0].controlId").value(control))
				.andExpect(jsonPath("$.muestras[0].resultados[0].unidad").value("mm"))
				.andExpect(jsonPath("$.muestras[0].resultados[0].criterioAplicado.minimo").value(1.125))
				.andExpect(jsonPath("$.muestras[0].resultados[0].resultado").value("CONFORME"));
		mvc.perform(get("/api/v1/" + ruta + "/{muestra}", muestra).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.resultados[0].id").value(medicion));
		mvc.perform(put("/api/v1/resultados-inspeccion/{id}", medicion).with(calidad).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(resultado.replace("1.2", "1.3")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.valor").value(1.3))
				.andExpect(jsonPath("$.criterioAplicado.minimo").value(1.125));
		mvc.perform(put("/api/v1/inspecciones/{id}", id).with(calidad).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datos)).andExpect(status().isOk())
				.andExpect(jsonPath("$.inspectorId").value(inspector)).andExpect(jsonPath("$.estado").value("PENDIENTE"));
	}

	@Test
	void registraInspeccionDeLoteConControlesDeSuOrigenYRespetaElAreaDeLaOrden() throws Exception {
		String area = altaArea("Área de origen de un lote inspeccionado");
		var calidad = usuarioDeArea("inspector-lote-local", area, "CALIDAD");
		var externo = usuarioDeArea("inspector-lote-externo", altaArea("Área ajena al lote"), "CALIDAD");
		var supervisor = usuarioDeArea("supervisor-lote-inspeccion", area, "SUPERVISION_PRODUCCION");
		String version = altaVersionParaOrden(true);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(area, version), supervisor).path("id").asText();
		String operacion = alta("operaciones-producto", """
				{"versionId":"%s","nombre":"Sellar","secuencia":1}
				""".formatted(version)).path("id").asText();
		String otraOperacion = alta("operaciones-producto", """
				{"versionId":"%s","nombre":"Cortar","secuencia":2}
				""".formatted(version)).path("id").asText();
		UUID origen = UUID.randomUUID();
		UUID lote = UUID.randomUUID();
		jdbc.update("INSERT INTO operaciones_orden (id, orden_id, operacion_producto_id) VALUES (?, ?, ?)",
				origen, UUID.fromString(orden), UUID.fromString(operacion));
		jdbc.update("INSERT INTO operaciones_orden (id, orden_id, operacion_producto_id) VALUES (?, ?, ?)",
				UUID.randomUUID(), UUID.fromString(orden), UUID.fromString(otraOperacion));
		jdbc.update("INSERT INTO lotes (id, codigo, operacion_origen_id) VALUES (?, ?, ?)", lote, "LOTE-INSPECCION", origen);
		String controlVersion = altaComo("controles-calidad", datosControlInspeccion("versionId", version), calidad)
				.path("id").asText();
		String controlOrigen = altaComo("controles-calidad", datosControlInspeccion("operacionId", operacion), calidad)
				.path("id").asText();
		String controlAjeno = altaComo("controles-calidad", datosControlInspeccion("operacionId", otraOperacion), calidad)
				.path("id").asText();
		String datos = "{\"loteId\":\"%s\",\"cantidadMuestras\":1}".formatted(lote);
		mvc.perform(post("/api/v1/inspecciones").with(csrf()).accept(MediaType.APPLICATION_JSON)
				.contentType(MediaType.APPLICATION_JSON).content(datos)).andExpect(status().isUnauthorized());
		enviarAlta("inspecciones", datos, externo).andExpect(status().isForbidden());
		enviarAlta("inspecciones", datos, supervisor).andExpect(status().isForbidden());
		enviarAlta("inspecciones", agregarCampo(datos, "ordenId", orden), calidad).andExpect(status().isBadRequest());
		String id = altaComo("inspecciones", datos, calidad).path("id").asText();
		String ruta = "inspecciones/" + id + "/muestras";
		String muestra = altaComo(ruta, "{\"numero\":1}", calidad).path("id").asText();
		String otroId = altaComo("inspecciones", datos, calidad).path("id").asText();
		String otraMuestra = altaComo("inspecciones/" + otroId + "/muestras", "{\"numero\":1}", calidad).path("id").asText();
		enviarAlta("resultados-inspeccion", datosResultadoInspeccion(id, otraMuestra, controlVersion, "mm"), calidad)
				.andExpect(status().isNotFound());
		enviarAlta("resultados-inspeccion", datosResultadoInspeccion(id, muestra, controlAjeno, "mm"), calidad)
				.andExpect(status().isBadRequest());
		String medicion = datosResultadoInspeccion(id, muestra, controlOrigen, "mm");
		enviarAlta("resultados-inspeccion", medicion, externo).andExpect(status().isForbidden());
		String resultado = altaComo("resultados-inspeccion", medicion, calidad).path("id").asText();
		mvc.perform(get("/api/v1/resultados-inspeccion/{id}", resultado).with(calidad)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/resultados-inspeccion/{id}", resultado).with(externo)).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/inspecciones/{id}", id).with(externo)).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/inspecciones/{id}", id).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.loteId").value(lote.toString()))
				.andExpect(jsonPath("$.controles.length()").value(2))
				.andExpect(jsonPath("$.muestras[0].resultados[0].id").value(resultado));
		String directa = altaComo("inspecciones", datos.replace("loteId", "ordenId").replace(lote.toString(), orden),
				calidad).path("id").asText();
		String muestraOrden = altaComo("inspecciones/" + directa + "/muestras", "{\"numero\":1}", calidad).path("id").asText();
		enviarAlta("resultados-inspeccion", datosResultadoInspeccion(directa, muestraOrden, controlAjeno, "mm"), calidad)
				.andExpect(status().isCreated());
	}

	private static String datosControlInspeccion(String tipo, String id) {
		return """
				{"%s":"%s","nombre":"Dimensión de inspección","unidad":"mm",
				"criterio":{"minimo":1.125},"obligatorio":true}
				""".formatted(tipo, id);
	}

	private static String datosResultadoInspeccion(String inspeccion, String muestra, String control, String unidad) {
		return """
				{"inspeccionId":"%s","muestraId":"%s","controlId":"%s","valor":1.2,"unidad":"%s",
				"criterioAplicado":{"minimo":99},"resultado":"CONFORME"}
				""".formatted(inspeccion, muestra, control, unidad);
	}

	@Test
	void apruebaSoloLaInspeccionCompletaYSinDesviacionesConSusCriteriosOriginales() throws Exception {
		String area = altaArea("Área para aprobar inspecciones");
		String cuenta = altaUsuario("inspector-aprobacion", area, true);
		asignarRol(cuenta, "CALIDAD");
		asignarRol(cuenta, "SUPERVISION_PRODUCCION");
		var calidad = user("inspector-aprobacion");
		var externo = usuarioDeArea("inspector-aprobacion-externo", altaArea("Área ajena a la aprobación"), "CALIDAD");
		var sinRol = usuarioDeArea("operador-aprobacion", area, "OPERACION");
		String version = altaVersionParaOrden(true);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(area, version), calidad).path("id").asText();
		String datosControl = datosControlInspeccion("versionId", version)
				.replace("1.125", "0.9,\"maximo\":1.1");
		String control = altaComo("controles-calidad", datosControl, calidad).path("id").asText();
		String id = altaComo("inspecciones", "{\"ordenId\":\"%s\",\"cantidadMuestras\":2}".formatted(orden), calidad)
				.path("id").asText();
		String ruta = "/api/v1/inspecciones/{id}";
		String rutaMuestras = "inspecciones/" + id + "/muestras";
		String primera = altaComo(rutaMuestras, "{\"numero\":1}", calidad).path("id").asText();
		String datosPrimera = datosResultadoInspeccion(id, primera, control, "mm").replace("\"valor\":1.2", "\"valor\":0.8");
		String medicion = altaComo("resultados-inspeccion", datosPrimera, calidad).path("id").asText();

		mvc.perform(get(ruta + "/evaluacion", id).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
		mvc.perform(get(ruta + "/evaluacion", id).with(sinRol)).andExpect(status().isForbidden());
		mvc.perform(get(ruta + "/evaluacion", id).with(externo)).andExpect(status().isNotFound());
		mvc.perform(post(ruta + "/aprobar", id).with(externo).with(csrf())).andExpect(status().isForbidden());
		mvc.perform(post(ruta + "/aprobar", id).with(calidad).with(csrf())).andExpect(status().isConflict())
				.andExpect(jsonPath("$.evaluacion.muestrasFaltantes[0].desde").value(2))
				.andExpect(jsonPath("$.evaluacion.muestrasFaltantes[0].hasta").value(2));
		String segunda = altaComo(rutaMuestras, "{\"numero\":2}", calidad).path("id").asText();

		mvc.perform(put("/api/v1/controles-calidad/{id}", control).with(calidad).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datosControl.replace("0.9", "0.7").replace("true", "false")))
				.andExpect(status().isOk());
		mvc.perform(post(ruta + "/aprobar", id).with(calidad).with(csrf())).andExpect(status().isConflict())
				.andExpect(jsonPath("$.evaluacion.muestrasFaltantes").isEmpty())
				.andExpect(jsonPath("$.evaluacion.controlesFaltantes[0].numeroMuestra").value(2))
				.andExpect(jsonPath("$.evaluacion.controlesFaltantes[0].controlId").value(control));
		altaComo("resultados-inspeccion", datosResultadoInspeccion(id, segunda, control, "mm")
				.replace("\"valor\":1.2", "\"valor\":1.1"), calidad);
		// 0.8 y 1.1 promedian 0.95, dentro del rango, pero la primera medición debe fallar.
		mvc.perform(get(ruta + "/evaluacion", id).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.completa").value(true))
				.andExpect(jsonPath("$.puedeAprobar").value(false))
				.andExpect(jsonPath("$.mediciones[1].resultado").value("CONFORME"))
				.andExpect(jsonPath("$.desviaciones.length()").value(1))
				.andExpect(jsonPath("$.desviaciones[0].numeroMuestra").value(1))
				.andExpect(jsonPath("$.desviaciones[0].motivo").value("BAJO_MINIMO"))
				.andExpect(jsonPath("$.desviaciones[0].controlId").value(control))
				.andExpect(jsonPath("$.desviaciones[0].criterioAplicado.minimo").value(0.9));
		mvc.perform(post(ruta + "/aprobar", id).with(calidad).with(csrf())).andExpect(status().isConflict());
		mvc.perform(get(ruta, id).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PENDIENTE"));

		String datosCorregidos = datosPrimera.replace("\"valor\":0.8", "\"valor\":0.9");
		mvc.perform(put("/api/v1/resultados-inspeccion/{id}", medicion).with(calidad).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datosCorregidos)).andExpect(status().isOk());
		mvc.perform(get(ruta + "/evaluacion", id).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.puedeAprobar").value(true)).andExpect(jsonPath("$.desviaciones").isEmpty());

		CyclicBarrier inicio = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<Integer> aprobar = () -> {
				inicio.await(10, TimeUnit.SECONDS);
				return mvc.perform(post(ruta + "/aprobar", id).with(calidad).with(csrf())).andReturn().getResponse().getStatus();
			};
			var primeraSolicitud = ejecutor.submit(aprobar);
			var segundaSolicitud = ejecutor.submit(aprobar);
			assertThat(new int[]{primeraSolicitud.get(15, TimeUnit.SECONDS), segundaSolicitud.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(200, 409);
		}
		mvc.perform(get(ruta, id).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("APROBADA"))
				.andExpect(jsonPath("$.muestras[0].resultados[0].resultado").value("CONFORME"))
				.andExpect(jsonPath("$.muestras[1].resultados[0].resultado").value("CONFORME"));
		enviarAlta(rutaMuestras, "{\"numero\":1}", calidad).andExpect(status().isConflict());
		mvc.perform(put(ruta, id).with(calidad).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"ordenId\":\"%s\",\"cantidadMuestras\":3}".formatted(orden))).andExpect(status().isConflict());
		mvc.perform(delete("/api/v1/resultados-inspeccion/{id}", medicion).with(calidad).with(csrf()))
				.andExpect(status().isConflict());
	}

	@Test
	void impideAprobarMuestrasSinControlesConfiguradosOSinMediciones() throws Exception {
		String area = altaArea("Área de inspecciones sin evidencia");
		String cuenta = altaUsuario("inspector-sin-evidencia", area, true);
		asignarRol(cuenta, "CALIDAD");
		asignarRol(cuenta, "SUPERVISION_PRODUCCION");
		var calidad = user("inspector-sin-evidencia");
		String version = altaVersionParaOrden(true);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(area, version), calidad).path("id").asText();
		String datos = "{\"ordenId\":\"%s\",\"cantidadMuestras\":1}".formatted(orden);
		String inspeccion = altaComo("inspecciones", datos, calidad).path("id").asText();
		String muestra = altaComo("inspecciones/" + inspeccion + "/muestras", "{\"numero\":1}", calidad).path("id").asText();
		String ruta = "/api/v1/inspecciones/{id}";
		mvc.perform(get(ruta + "/evaluacion", inspeccion).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.muestrasRegistradas").value(1))
				.andExpect(jsonPath("$.completa").value(false))
				.andExpect(jsonPath("$.puedeAprobar").value(false))
				.andExpect(jsonPath("$.bloqueos[0].codigo").value("SIN_CONTROLES_CONFIGURADOS"))
				.andExpect(jsonPath("$.bloqueos[1].codigo").value("SIN_MEDICIONES_EVALUABLES"));
		mvc.perform(post(ruta + "/aprobar", inspeccion).with(calidad).with(csrf())).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("sin controles aplicables")))
				.andExpect(jsonPath("$.evaluacion.bloqueos[0].codigo").value("SIN_CONTROLES_CONFIGURADOS"));

		String control = altaComo("controles-calidad", datosControlInspeccion("versionId", version)
				.replace("true", "false"), calidad).path("id").asText();
		enviarAlta("resultados-inspeccion", datosResultadoInspeccion(inspeccion, muestra, control, "mm"), calidad)
				.andExpect(status().isBadRequest());
		mvc.perform(post(ruta + "/aprobar", inspeccion).with(calidad).with(csrf())).andExpect(status().isConflict())
				.andExpect(jsonPath("$.evaluacion.bloqueos[0].codigo").value("SIN_CONTROLES_CONFIGURADOS"));

		String nueva = altaComo("inspecciones", datos, calidad).path("id").asText();
		String muestraNueva = altaComo("inspecciones/" + nueva + "/muestras", "{\"numero\":1}", calidad).path("id").asText();
		mvc.perform(post(ruta + "/aprobar", nueva).with(calidad).with(csrf())).andExpect(status().isConflict())
				.andExpect(jsonPath("$.evaluacion.controlesFaltantes").isEmpty())
				.andExpect(jsonPath("$.evaluacion.bloqueos.length()").value(1))
				.andExpect(jsonPath("$.evaluacion.bloqueos[0].codigo").value("SIN_MEDICIONES_EVALUABLES"));
		altaComo("resultados-inspeccion", datosResultadoInspeccion(nueva, muestraNueva, control, "mm"), calidad);
		mvc.perform(post(ruta + "/aprobar", nueva).with(calidad).with(csrf())).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("APROBADA"));
	}

	@Test
	void bloqueaLaAprobacionDeMedicionesConCriterioDesconocidoOValorNoNumerico() throws Exception {
		String area = altaArea("Área para criterios no evaluables");
		String cuenta = altaUsuario("inspector-criterios-no-evaluables", area, true);
		asignarRol(cuenta, "CALIDAD");
		asignarRol(cuenta, "SUPERVISION_PRODUCCION");
		var calidad = user("inspector-criterios-no-evaluables");
		String version = altaVersionParaOrden(true);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(area, version), calidad).path("id").asText();
		String regla = datosControlInspeccion("versionId", version);
		String criterioDesconocido = altaComo("controles-calidad", regla.replace("minimo", "longitud"), calidad).path("id").asText();
		String criterioNumerico = altaComo("controles-calidad", regla.replace("minimo", "maximo").replace("1.125", "10"),
				calidad).path("id").asText();
		String id = altaComo("inspecciones", "{\"ordenId\":\"%s\",\"cantidadMuestras\":1}".formatted(orden), calidad)
				.path("id").asText();
		String muestra = altaComo("inspecciones/" + id + "/muestras", "{\"numero\":1}", calidad).path("id").asText();
		altaComo("resultados-inspeccion", datosResultadoInspeccion(id, muestra, criterioDesconocido, "mm"), calidad);
		String datosMedicion = datosResultadoInspeccion(id, muestra, criterioNumerico, "mm");
		String valorTexto = datosMedicion.replace("\"valor\":1.2", "\"valor\":\"20\"");
		String medicion = altaComo("resultados-inspeccion", valorTexto, calidad).path("id").asText();
		String ruta = "/api/v1/inspecciones/{id}";
		var bloqueada = deserializar(mvc.perform(post(ruta + "/aprobar", id).with(calidad).with(csrf()))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.evaluacion.completa").value(true))
				.andExpect(jsonPath("$.evaluacion.bloqueos[0].codigo").value("SIN_MEDICIONES_EVALUABLES")));
		var desviaciones = StreamSupport.stream(bloqueada.path("evaluacion").path("desviaciones").spliterator(), false).toList();
		assertThat(desviaciones).extracting(nodo -> nodo.path("motivo").asText())
				.containsExactlyInAnyOrder("CRITERIO_NO_EVALUABLE", "VALOR_NO_NUMERICO");
		assertThat(desviaciones).allSatisfy(nodo -> assertThat(nodo.path("resultado").asText()).isEqualTo("NO_EVALUABLE"));
		mvc.perform(get("/api/v1/resultados-inspeccion/{id}", medicion).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.resultado").value("NO_EVALUABLE"));
		mvc.perform(put("/api/v1/resultados-inspeccion/{id}", medicion).with(calidad).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datosMedicion.replace("\"valor\":1.2", "\"valor\":20")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.resultado").value("NO_CONFORME"));
		var evaluada = deserializar(mvc.perform(get(ruta + "/evaluacion", id).with(calidad)).andExpect(status().isOk()));
		assertThat(StreamSupport.stream(evaluada.path("desviaciones").spliterator(), false).toList())
				.extracting(nodo -> nodo.path("motivo").asText()).containsExactlyInAnyOrder("CRITERIO_NO_EVALUABLE", "SOBRE_MAXIMO");
		var detalle = deserializar(mvc.perform(get(ruta, id).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PENDIENTE")));
		var detalleMuestra = deserializar(mvc.perform(get(ruta + "/muestras/{muestra}", id, muestra).with(calidad))
				.andExpect(status().isOk()));
		for (var vista : List.of(detalle.path("muestras").get(0), detalleMuestra)) {
			assertThat(StreamSupport.stream(vista.path("resultados").spliterator(), false)
					.filter(nodo -> medicion.equals(nodo.path("id").asText()))
					.map(nodo -> nodo.path("resultado").asText()).toList()).containsExactly("NO_CONFORME");
		}
	}

	@Test
	void conservaResultadosSinMuestraAlMigrarYProtegeLaIntegridadDeLosNuevos() throws Exception {
		String areaHistorica = altaArea("Área de inspecciones históricas");
		String inspector = altaUsuario("inspector-resultados-historicos", areaHistorica, true);
		asignarRol(inspector, "CALIDAD");
		asignarRol(inspector, "SUPERVISION_PRODUCCION");
		var calidad = user("inspector-resultados-historicos");
		String esquema = "muestras_inspeccion_test";
		var migraciones = Flyway.configure().dataSource(dataSource).schemas(esquema).defaultSchema(esquema)
				.locations("classpath:db/migration");
		migraciones.target(MigrationVersion.fromVersion("14")).load().migrate();
		UUID area = UUID.fromString(areaHistorica);
		UUID orden = UUID.randomUUID();
		UUID inspeccion = UUID.randomUUID();
		UUID otraInspeccion = UUID.randomUUID();
		UUID control = UUID.randomUUID();
		UUID resultado = UUID.randomUUID();
		jdbc.update("INSERT INTO muestras_inspeccion_test.areas (id) VALUES (?)", area);
		jdbc.update("INSERT INTO muestras_inspeccion_test.ordenes_produccion (id, area_id) VALUES (?, ?)", orden, area);
		jdbc.update("INSERT INTO muestras_inspeccion_test.inspecciones (id, orden_id) VALUES (?, ?), (?, ?)",
				inspeccion, orden, otraInspeccion, orden);
		jdbc.update("INSERT INTO muestras_inspeccion_test.controles_calidad (id) VALUES (?)", control);
		jdbc.update("""
				INSERT INTO muestras_inspeccion_test.resultados_inspeccion
				    (id, inspeccion_id, control_id, valor, criterio_aplicado, resultado)
				VALUES (?, ?, ?, '1.25', '{"maximo":2}', 'CONFORME')
				""", resultado, inspeccion, control);
		migraciones.target(MigrationVersion.LATEST).load().migrate();
		assertThat(jdbc.queryForObject("""
				SELECT muestra_id IS NULL AND unidad IS NULL AND valor = '1.25'::jsonb
				       AND criterio_aplicado = '{"maximo":2}'::jsonb AND resultado = 'CONFORME'
				FROM muestras_inspeccion_test.resultados_inspeccion WHERE id = ?
				""", Boolean.class, resultado)).isTrue();

		UUID muestra = UUID.randomUUID();
		jdbc.update("INSERT INTO muestras_inspeccion_test.muestras_inspeccion (id, inspeccion_id, numero) VALUES (?, ?, 1)",
				muestra, inspeccion);
		String medicion = """
				INSERT INTO muestras_inspeccion_test.resultados_inspeccion (id, inspeccion_id, control_id, muestra_id)
				VALUES (?, ?, ?, ?)
				""";
		assertThatThrownBy(() -> jdbc.update(medicion, UUID.randomUUID(), otraInspeccion, control, muestra))
				.hasMessageContaining("fk_resultados_muestra_inspeccion");
		jdbc.update(medicion, UUID.randomUUID(), inspeccion, control, muestra);
		assertThatThrownBy(() -> jdbc.update(medicion, UUID.randomUUID(), inspeccion, control, muestra))
				.hasMessageContaining("uq_resultados_muestra_control");

		String version = altaVersionParaOrden(true);
		String ordenPublica = altaComo("ordenes-produccion", datosAltaOrden(areaHistorica, version), calidad).path("id").asText();
		jdbc.update("INSERT INTO inspecciones (id, orden_id) VALUES (?, ?)", inspeccion, UUID.fromString(ordenPublica));
		jdbc.update("INSERT INTO controles_calidad (id) VALUES (?)", control);
		jdbc.update("""
				INSERT INTO resultados_inspeccion (id, inspeccion_id, control_id, valor, criterio_aplicado, resultado)
				SELECT id, inspeccion_id, control_id, valor, criterio_aplicado, resultado
				FROM muestras_inspeccion_test.resultados_inspeccion WHERE id = ?
				""", resultado);
		mvc.perform(get("/api/v1/inspecciones/{id}", inspeccion).with(calidad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.registroPorMuestras").value(false))
				.andExpect(jsonPath("$.muestrasRegistradas").value(0))
				.andExpect(jsonPath("$.resultadosSinMuestra[0].id").value(resultado.toString()))
				.andExpect(jsonPath("$.resultadosSinMuestra[0].criterioAplicado.maximo").value(2))
				.andExpect(jsonPath("$.resultadosSinMuestra[0].resultado").value("CONFORME"));
		mvc.perform(get("/api/v1/inspecciones/{id}/evaluacion", inspeccion).with(calidad)).andExpect(status().isConflict());
		mvc.perform(post("/api/v1/inspecciones/{id}/aprobar", inspeccion).with(calidad).with(csrf()))
				.andExpect(status().isConflict());
	}

	@Test
	void validaCriterioYAlcanceDelControlDeCalidad() throws Exception {
		String version = alta("versiones-producto", """
				{"version":1}
				""").path("id").asText();
		String otraVersion = alta("versiones-producto", """
				{"version":2}
				""").path("id").asText();
		String operacion = alta("operaciones-producto", """
				{"versionId":"%s","nombre":"Corte","secuencia":1}
				""".formatted(version)).path("id").asText();
		String datos = """
				{"versionId":"%s","operacionId":"%s","nombre":"Espesor","unidad":"mm",
				"criterio":{"minimo":1.125,"maximo":1.375},"obligatorio":true}
				""";
		JsonNode control = alta("controles-calidad", datos.formatted(version, operacion));
		assertThat(control.path("obligatorio").asBoolean()).isTrue();
		assertThat(control.path("criterio").path("minimo").decimalValue()).isEqualByComparingTo("1.125");
		enviarAlta("controles-calidad", datos.formatted(otraVersion, operacion), user("operador"))
				.andExpect(status().isBadRequest());
		enviarAlta("controles-calidad", """
				{"versionId":"%s","nombre":"Espesor","unidad":"mm","criterio":{},"obligatorio":true}
				""".formatted(version), user("operador")).andExpect(status().isBadRequest());
		enviarAlta("controles-calidad", """
				{"nombre":"Espesor","unidad":"mm","criterio":{"minimo":1},"obligatorio":true}
				""", user("operador")).andExpect(status().isBadRequest());
	}

	@Test
	void consultaUnidadesCompatiblesYExigeUnidadEnLosCatalogos() throws Exception {
		String agua = alta("recursos-ambientales", """
				{"codigo":"AGUA","nombre":"Agua","unidad":"m3","activo":true}
				""").path("id").asText();
		mvc.perform(get("/api/v1/recursos-ambientales/{id}/unidades", agua).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.unidad").value("m3"))
				.andExpect(jsonPath("$.factores.L").value(0.001))
				.andExpect(jsonPath("$.factores.kg").doesNotExist());
		String paquetes = alta("recursos-ambientales", """
				{"codigo":"PAQUETES","nombre":"Paquetes","unidad":"paquete","activo":true}
				""").path("id").asText();
		mvc.perform(get("/api/v1/recursos-ambientales/{id}/unidades", paquetes).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.factores").isMap())
				.andExpect(jsonPath("$.factores.paquete").value(1));
		JsonNode residuo = alta("tipos-residuo", """
				{"codigo":"METAL","nombre":"Metal","unidad":"kg","activo":true}
				""");
		assertThat(residuo.path("unidad").asText()).isEqualTo("kg");
		for (String recurso : new String[]{"recursos-ambientales", "tipos-residuo"}) {
			enviarAlta(recurso, """
					{"codigo":"SIN-UNIDAD","nombre":"Sin unidad","unidad":" ","activo":true}
					""", user("operador")).andExpect(status().isBadRequest());
		}
	}

	@Test
	void registraReportesConYSinEvidenciaConAutorYFechaDelServidor() throws Exception {
		String area = altaArea("Calderas");
		String autor = altaUsuario("reportante", area, true);
		String otraCuenta = altaUsuario("otra-cuenta", area, true);
		Instant antes = Instant.now().minusSeconds(1);
		JsonNode reporte = deserializar(enviarAlta("reportes-seguridad", """
				{"areaId":"%s","ubicacion":"Válvula 3","descripcion":"Hay una fuga","autorId":"%s",
				"reportadoEn":"2000-01-01T00:00:00Z","estado":"CERRADO",
				"evidencias":[{"nombre":"Foto","archivo":"evidencias/fuga.jpg","autorId":"%s"}]}
				""".formatted(area, otraCuenta, otraCuenta), user("reportante"))
				.andExpect(status().isCreated())
				.andExpect(header().exists("Location")));
		String id = reporte.path("id").asText();
		String fecha = reporte.path("reportadoEn").asText();
		assertThat(reporte.path("autorId").asText()).isEqualTo(autor);
		assertThat(reporte.path("estado").asText()).isEqualTo("ABIERTO");
		assertThat(Instant.parse(fecha)).isBetween(antes, Instant.now());

		mvc.perform(get("/api/v1/reportes-seguridad/{id}/adjuntos", id).with(user("reportante")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].archivo").value("evidencias/fuga.jpg"))
				.andExpect(jsonPath("$.content[0].reporteSeguridadId").value(id))
				.andExpect(jsonPath("$.content[0].autorId").value(autor))
				.andExpect(jsonPath("$.content[0].creadoEn").value(fecha));

		JsonNode sinEvidencia = deserializar(enviarAlta("reportes-seguridad", reporteEn(area), user("reportante"))
				.andExpect(status().isCreated()));
		mvc.perform(get("/api/v1/reportes-seguridad/{id}/adjuntos", sinEvidencia.path("id").asText())
						.with(user("reportante")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(0));
	}

	@Test
	void guardaLaImagenMultipartYLaSirveSoloParaElReporteYAreaCorrespondientes() throws Exception {
		String area = altaArea("Soldadura");
		String areaAjena = altaArea("Pintura");
		String autor = altaUsuario("reportante-imagen", area, true);
		altaUsuario("lector-area-ajena", areaAjena, true);
		RequestPostProcessor reportante = user("reportante-imagen");

		for (String formato : new String[]{"png", "jpeg"}) {
			byte[] bytes = datosImagen(formato);
			JsonNode reporte = deserializar(mvc.perform(multipart("/api/v1/reportes-seguridad")
							.file(parteReporte(area))
							.file(new MockMultipartFile("imagen", "peligro." + formato, "application/octet-stream", bytes))
							.with(reportante).with(csrf()))
					.andExpect(status().isCreated()));
			String id = reporte.path("id").asText();
			JsonNode evidencias = deserializar(mvc.perform(get("/api/v1/reportes-seguridad/{id}/adjuntos", id)
							.with(reportante))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.content.length()").value(1))
					.andExpect(jsonPath("$.content[0].autorId").value(autor))
					.andExpect(jsonPath("$.content[0].reporteSeguridadId").value(id)));
			JsonNode evidencia = evidencias.path("content").get(0);
			String ruta = evidencia.path("archivo").asText();
			assertThat(ruta).isEqualTo("/api/v1/reportes-seguridad/" + id + "/adjuntos/"
					+ evidencia.path("id").asText() + "/imagen");

			mvc.perform(get(ruta).with(reportante))
					.andExpect(status().isOk())
					.andExpect(content().contentType("image/" + formato))
					.andExpect(content().bytes(bytes));
			mvc.perform(get(ruta).with(user("lector-area-ajena"))).andExpect(status().isForbidden());

			JsonNode otroReporte = deserializar(enviarAlta("reportes-seguridad", reporteEn(area), reportante)
					.andExpect(status().isCreated()));
			mvc.perform(get("/api/v1/reportes-seguridad/{reporte}/adjuntos/{adjunto}/imagen",
							otroReporte.path("id").asText(), evidencia.path("id").asText()).with(reportante))
					.andExpect(status().isNotFound());
		}
	}

	@Test
	void rechazaImagenesInvalidasOGrandesSinCrearElReporte() throws Exception {
		String area = altaArea("Fundición");
		altaUsuario("reportante-archivo", area, true);
		RequestPostProcessor reportante = user("reportante-archivo");
		long totalReportes = reportes.count();
		long totalAdjuntos = adjuntos.count();
		mvc.perform(multipart("/api/v1/reportes-seguridad").file(parteReporte(area))
						.file(new MockMultipartFile("imagen", "falso.png", "image/png", new byte[]{1, 2, 3}))
						.with(reportante).with(csrf()))
				.andExpect(status().isBadRequest());
		mvc.perform(multipart("/api/v1/reportes-seguridad").file(parteReporte(area))
						.file(new MockMultipartFile("imagen", "vacio.png", "image/png", new byte[0]))
						.with(reportante).with(csrf()))
				.andExpect(status().isBadRequest());
		mvc.perform(multipart("/api/v1/reportes-seguridad").file(parteReporte(area))
						.file(new MockMultipartFile("imagen", "grande.png", "image/png", new byte[5 * 1024 * 1024 + 1]))
						.with(reportante).with(csrf()))
				.andExpect(status().is(413));
		assertThat(reportes.count()).isEqualTo(totalReportes);
		assertThat(adjuntos.count()).isEqualTo(totalAdjuntos);
	}

	@Test
	void revierteReporteYEvidenciasSiUnaEvidenciaFalla() throws Exception {
		String area = altaArea("Recepción");
		altaUsuario("reportante-transaccion", area, true);
		long totalReportes = reportes.count();
		long totalAdjuntos = adjuntos.count();
		enviarAlta("reportes-seguridad", """
				{"areaId":"%s","ubicacion":"Pasillo","descripcion":"Derrame",
				"evidencias":[{"nombre":"Foto","archivo":"foto.jpg"},
				              {"nombre":"Inválido","archivo":"archivo\\u0000.jpg"}]}
				""".formatted(area), user("reportante-transaccion"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("Uno de los valores no cumple las restricciones de la base de datos."));
		assertThat(reportes.count()).isEqualTo(totalReportes);
		assertThat(adjuntos.count()).isEqualTo(totalAdjuntos);
	}

	@Test
	void rechazaReportesFueraDelAreaOConIdentidadInvalida() throws Exception {
		String area = altaArea("Producción");
		String otraArea = altaArea("Almacén");
		altaUsuario("reportante-inactivo", area, false);
		altaUsuario("reportante-otra-area", otraArea, true);
		altaUsuario("reportante-ambiguo", area, true);
		altaUsuario("reportante-ambiguo", area, true);
		String datos = reporteEn(area);
		mvc.perform(post("/api/v1/reportes-seguridad").with(csrf()).accept(MediaType.APPLICATION_JSON)
						.contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isUnauthorized());
		for (String identidad : new String[]{"sin-vinculo", "reportante-inactivo", "reportante-otra-area", "reportante-ambiguo"}) {
			enviarAlta("reportes-seguridad", datos, user(identidad)).andExpect(status().isForbidden());
		}
	}

	@Test
	void filtraReportesYAdjuntosDeOtrosAutoresEnLaMismaArea() throws Exception {
		String area = altaArea("Área compartida de reportes");
		altaUsuario("autor-reportes", area, true);
		altaUsuario("otro-autor-reportes", area, true);
		RequestPostProcessor autor = user("autor-reportes");
		RequestPostProcessor otroAutor = user("otro-autor-reportes");
		RequestPostProcessor seguridad = usuarioDeArea("seguridad-reportes", area, "SEGURIDAD_INDUSTRIAL");
		String datos = """
				{"areaId":"%s","ubicacion":"Pasillo","descripcion":"Obstáculo",
				"evidencias":[{"nombre":"Foto","archivo":"foto.jpg"}]}
				""".formatted(area);
		String propio = altaComo("reportes-seguridad", datos, autor).path("id").asText();
		String ajeno = altaComo("reportes-seguridad", datos, otroAutor).path("id").asText();
		mvc.perform(get("/api/v1/reportes-seguridad").with(autor).param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(propio));
		mvc.perform(get("/api/v1/adjuntos").with(autor).param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].reporteSeguridadId").value(propio));
		mvc.perform(get("/api/v1/reportes-seguridad/{id}/adjuntos", ajeno).with(autor))
				.andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/reportes-seguridad").with(seguridad).param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2));
	}

	@Test
	void asignaAccionesDeSeguridadConResponsableActivoDelArea() throws Exception {
		String area = altaArea("Área para seguimiento");
		String responsable = altaUsuario("responsable-accion", area, true);
		String jefe = altaUsuario("jefe-seguridad", area, true);
		asignarRol(jefe, "SEGURIDAD_INDUSTRIAL");
		RequestPostProcessor seguridad = user("jefe-seguridad");
		RequestPostProcessor reportante = user("responsable-accion");
		String reporte = deserializar(enviarAlta("reportes-seguridad", reporteEn(area), reportante)
				.andExpect(status().isCreated())).path("id").asText();
		String datos = """
				{"reporteId":"%s","responsableId":"%s","accion":" Revisar el resguardo ",
				"fechaObjetivo":"2026-12-04","estado":"CERRADA"}
				""".formatted(reporte, responsable);
		enviarAlta("acciones-seguridad", datos, reportante).andExpect(status().isForbidden());
		JsonNode accion = deserializar(enviarAlta("acciones-seguridad", datos, seguridad)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.estado").value("PENDIENTE"))
				.andExpect(jsonPath("$.responsableId").value(responsable))
				.andExpect(jsonPath("$.reporteId").value(reporte))
				.andExpect(jsonPath("$.fechaObjetivo").value("2026-12-04")));
		String id = accion.path("id").asText();
		mvc.perform(get("/api/v1/acciones-seguridad/{id}", id).with(seguridad))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accion").value("Revisar el resguardo"));
		mvc.perform(put("/api/v1/acciones-seguridad/{id}", id).with(seguridad).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isForbidden());
	}

	@Test
	void rechazaAccionesConReporteOResponsableInvalido() throws Exception {
		String area = altaArea("Área de incidentes");
		String otraArea = altaArea("Área distinta del incidente");
		String jefe = altaUsuario("seguridad-incidentes", area, true);
		String jefeAjeno = altaUsuario("seguridad-externa", otraArea, true);
		String inactivo = altaUsuario("responsable-inactivo", area, false);
		asignarRol(jefe, "SEGURIDAD_INDUSTRIAL");
		asignarRol(jefeAjeno, "SEGURIDAD_INDUSTRIAL");
		RequestPostProcessor seguridad = user("seguridad-incidentes");
		String reporte = deserializar(enviarAlta("reportes-seguridad", reporteEn(area), seguridad)
				.andExpect(status().isCreated())).path("id").asText();
		String datos = """
				{"reporteId":"%s","responsableId":"%s","accion":"Revisar"}
				""";
		enviarAlta("acciones-seguridad", datos.formatted(reporte, jefe), user("seguridad-externa"))
				.andExpect(status().isForbidden());
		enviarAlta("acciones-seguridad", datos.formatted(reporte, jefeAjeno), seguridad)
				.andExpect(status().isBadRequest());
		enviarAlta("acciones-seguridad", datos.formatted(reporte, inactivo), seguridad)
				.andExpect(status().isBadRequest());
		enviarAlta("acciones-seguridad", datos.formatted(reporte, UUID.randomUUID()), seguridad)
				.andExpect(status().isNotFound());
		enviarAlta("acciones-seguridad", datos.formatted(UUID.randomUUID(), jefe), seguridad)
				.andExpect(status().isNotFound());
	}

	@Test
	void suspendeAlcancesYConservaElHistorialCronologicoConSusActores() throws Exception {
		String areaId = altaArea("Área de la cronología de seguridad");
		String autor = altaUsuario("autor-historial-seguridad", areaId, true);
		RequestPostProcessor seguridad = usuarioDeArea("seguridad-historial", areaId, "SEGURIDAD_INDUSTRIAL");
		RequestPostProcessor autorizador = usuarioDeArea("seguridad-reanuda", areaId, "SEGURIDAD_INDUSTRIAL");
		String suspendeId = usuarios.findTop2ByReferenciaAutenticacion("seguridad-historial").getFirst().getId().toString();
		String reanudaId = usuarios.findTop2ByReferenciaAutenticacion("seguridad-reanuda").getFirst().getId().toString();
		String produccionId = altaUsuario("produccion-historial-seguridad", areaId, true);
		asignarRol(produccionId, "RESPONSABLE_MANTENIMIENTO");
		asignarRol(produccionId, "SUPERVISION_PRODUCCION");
		RequestPostProcessor produccion = user("produccion-historial-seguridad");
		String linea = altaComo("lineas", """
				{"nombre":"Línea con actividad insegura","areaId":"%s","activo":true}
				""".formatted(areaId), produccion).path("id").asText();
		String orden = guardarOrdenProgramada(linea);
		String actividad = altaComo("operaciones-orden", """
				{"ordenId":"%s","secuencia":1}
				""".formatted(orden), produccion).path("id").asText();
		String reporte = altaComo("reportes-seguridad", reporteEn(areaId), user("autor-historial-seguridad"))
				.path("id").asText();
		String accionId = altaComo("acciones-seguridad", """
				{"reporteId":"%s","responsableId":"%s","accion":"Revisar resguardo","fechaObjetivo":"2000-01-01"}
				""".formatted(reporte, autor), seguridad).path("id").asText();
		String ruta = "reportes-seguridad/" + reporte + "/suspensiones";
		String area = """
				{"areaId":"%s","motivo":" Resguardo suelto ","suspendidoPor":"%s","inicio":"2000-01-01T00:00:00Z"}
				""".formatted(areaId, autor);
		var registroArea = enviarAlta(ruta, area, seguridad).andExpect(status().isCreated())
				.andExpect(jsonPath("$.suspendidoPor").value(suspendeId))
				.andExpect(jsonPath("$.areaId").value(areaId))
				.andExpect(jsonPath("$.motivo").value("Resguardo suelto"));
		var suspensionArea = deserializar(registroArea);
		String idArea = suspensionArea.path("id").asText();
		registroArea.andExpect(header().string("Location", "http://localhost/api/v1/suspensiones-actividad/" + idArea));
		enviarAlta(ruta, area, seguridad).andExpect(status().isConflict());
		var suspensionActividad = deserializar(enviarAlta(ruta, """
				{"operacionOrdenId":"%s","motivo":"Aislar estación"}
				""".formatted(actividad), seguridad).andExpect(status().isCreated())
			.andExpect(jsonPath("$.areaId").value(areaId))
				.andExpect(jsonPath("$.lineaId").value(linea))
				.andExpect(jsonPath("$.operacionOrdenId").value(actividad)));
		String idActividad = suspensionActividad.path("id").asText();

		String otroReporte = altaComo("reportes-seguridad", reporteEn(areaId), seguridad).path("id").asText();
		mvc.perform(post("/api/v1/reportes-seguridad/{reporte}/suspensiones/{id}/reanudar", otroReporte, idArea)
				.with(autorizador).with(csrf())).andExpect(status().isNotFound());
		var reanudacionArea = deserializar(mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", idArea)
				.with(autorizador).with(csrf())).andExpect(status().isOk())
				.andExpect(jsonPath("$.reanudadoPor").value(reanudaId)));
		mvc.perform(get("/api/v1/reportes-seguridad/{id}", reporte).with(seguridad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("SUSPENDIDO"));
		mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", idArea).with(seguridad).with(csrf()))
				.andExpect(status().isConflict());
		mvc.perform(get("/api/v1/suspensiones-actividad/{id}", idArea).with(seguridad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.reanudadoPor").value(reanudaId))
				.andExpect(jsonPath("$.reanudadoEn").value(reanudacionArea.path("reanudadoEn").asText()));
		mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", idActividad).with(autorizador).with(csrf()))
				.andExpect(status().isOk());

		var historial = deserializar(mvc.perform(get("/api/v1/reportes-seguridad/{id}/historial", reporte).with(seguridad))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estadoActual").value("REANUDADO"))
				.andExpect(jsonPath("$.eventos[0].actorId").value(autor))
				.andExpect(jsonPath("$.eventos[1].actorId").value(suspendeId))
				.andExpect(jsonPath("$.eventos[1].registroId").value(accionId))
				.andExpect(jsonPath("$.eventos[1].accion.responsableId").value(autor))
				.andExpect(jsonPath("$.eventos[1].accion.fechaObjetivo").value("2000-01-01"))
				.andExpect(jsonPath("$.eventos[2].estadoReporte").value("SUSPENDIDO"))
				.andExpect(jsonPath("$.eventos[3].suspension.operacionOrdenId").value(actividad))
				.andExpect(jsonPath("$.eventos[4].estadoReporte").value("SUSPENDIDO"))
				.andExpect(jsonPath("$.eventos[5].estadoReporte").value("REANUDADO"))
				.andExpect(jsonPath("$.eventos[5].actorId").value(reanudaId)));
		var eventos = StreamSupport.stream(historial.path("eventos").spliterator(), false).toList();
		assertThat(eventos).extracting(evento -> evento.path("tipo").asText()).containsExactly("REPORTE_REGISTRADO",
				"ACCION_ASIGNADA", "ACTIVIDAD_SUSPENDIDA", "ACTIVIDAD_SUSPENDIDA", "REANUDACION_AUTORIZADA", "REANUDACION_AUTORIZADA");
		assertThat(eventos).extracting(evento -> Instant.parse(evento.path("ocurridoEn").asText()))
				.isSorted().allSatisfy(fecha -> assertThat(fecha).isAfter(Instant.parse("2000-01-01T00:00:00Z")));
	}

	@Test
	void protegeSuspensionesEHistorialPorRolYAmbasAreasYConservaAccionesSinFecha() throws Exception {
		String externa = altaArea("Área externa de seguridad");
		String autorId = altaUsuario("autor-limite-suspensiones", areaPruebas, true);
		RequestPostProcessor autor = user("autor-limite-suspensiones");
		RequestPostProcessor local = usuarioDeArea("seguridad-alcance-local", areaPruebas, "SEGURIDAD_INDUSTRIAL");
		RequestPostProcessor fuera = usuarioDeArea("seguridad-alcance-ajeno", externa, "SEGURIDAD_INDUSTRIAL");
		String cuenta = altaComo("usuarios", """
				{"nombre":"Seguridad regional","referenciaAutenticacion":"seguridad-regional",
				"activo":true,"areasIds":["%s","%s"]}
				""".formatted(areaPruebas, externa), user("administrador")).path("id").asText();
		asignarRol(cuenta, "SEGURIDAD_INDUSTRIAL");
		RequestPostProcessor regional = user("seguridad-regional");
		String reporte = altaComo("reportes-seguridad", reporteEn(areaPruebas), autor).path("id").asText();
		String ruta = "reportes-seguridad/" + reporte + "/suspensiones";
		String datos = """
				{"areaId":"%s","motivo":"Riesgo en otra área"}
				""".formatted(externa);
		mvc.perform(post("/api/v1/" + ruta).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isUnauthorized());
		enviarAlta(ruta, datos, autor).andExpect(status().isForbidden());
		enviarAlta(ruta, datos, fuera).andExpect(status().isForbidden());
		enviarAlta(ruta, datos, local).andExpect(status().isForbidden());
		enviarAlta(ruta, agregarCampo(datos, "lineaId", UUID.randomUUID().toString()), regional)
				.andExpect(status().isBadRequest());
		enviarAlta(ruta, """
				{"motivo":"Sin alcance"}
				""", regional).andExpect(status().isBadRequest());
		enviarAlta(ruta, datos.replace("Riesgo en otra área", "  "), regional).andExpect(status().isBadRequest());
		String suspension = altaComo(ruta, datos, regional).path("id").asText();
		mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", suspension).with(csrf()))
				.andExpect(status().isUnauthorized());
		for (var usuario : List.of(autor, local, fuera)) {
			mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", suspension).with(usuario).with(csrf()))
					.andExpect(status().isForbidden());
		}
		enviarAlta("suspensiones-actividad", datos, regional).andExpect(status().isForbidden());
		mvc.perform(put("/api/v1/suspensiones-actividad/{id}", suspension).with(regional).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datos)).andExpect(status().isForbidden());
		mvc.perform(delete("/api/v1/suspensiones-actividad/{id}", suspension).with(regional).with(csrf()))
				.andExpect(status().isForbidden());
		String rutaHistorial = "/api/v1/reportes-seguridad/{id}/historial";
		mvc.perform(get(rutaHistorial, reporte)).andExpect(status().isUnauthorized());
		mvc.perform(get(rutaHistorial, reporte).with(autor)).andExpect(status().isForbidden());
		mvc.perform(get(rutaHistorial, reporte).with(fuera)).andExpect(status().isNotFound());
		UUID legado = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO acciones_seguridad (id, reporte_id, responsable_id, accion, fecha_objetivo, estado)
				VALUES (?, ?, ?, 'Acción anterior', DATE '2020-01-01', 'PENDIENTE')
				""", legado, UUID.fromString(reporte), UUID.fromString(autorId));
		var historial = deserializar(mvc.perform(get(rutaHistorial, reporte).with(local)).andExpect(status().isOk())
				.andExpect(jsonPath("$.eventos.length()").value(2))
				.andExpect(jsonPath("$.eventos[1].registroId").value(legado.toString()))
				.andExpect(jsonPath("$.eventos[1].accion.responsableId").value(autorId)));
		assertThat(historial.toString()).doesNotContain(suspension, externa);
		assertThat(historial.path("eventos").get(1).path("ocurridoEn").isNull()).isTrue();
		assertThat(historial.path("eventos").get(1).path("actorId").isNull()).isTrue();
		mvc.perform(get(rutaHistorial, reporte).with(regional)).andExpect(status().isOk())
				.andExpect(jsonPath("$.eventos.length()").value(3))
				.andExpect(jsonPath("$.eventos[1].registroId").value(suspension));
	}

	@Test
	void registraUnaSolaAutorizacionAnteReanudacionesSimultaneas() throws Exception {
		RequestPostProcessor seguridad = usuarioDeArea("seguridad-reanudacion-simultanea", areaPruebas,
				"SEGURIDAD_INDUSTRIAL");
		String reporte = altaComo("reportes-seguridad", reporteEn(areaPruebas), seguridad).path("id").asText();
		String ruta = "reportes-seguridad/" + reporte + "/suspensiones";
		String linea = altaLineaPersonal("Línea de reanudaciones simultáneas");
		String suspension = altaComo(ruta, """
				{"lineaId":"%s","motivo":"Resguardo pendiente"}
				""".formatted(linea), seguridad).path("id").asText();
		CyclicBarrier inicio = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<Integer> reanudar = () -> {
				inicio.await(10, TimeUnit.SECONDS);
				return mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", suspension).with(seguridad).with(csrf()))
						.andReturn().getResponse().getStatus();
			};
			var primera = ejecutor.submit(reanudar);
			var segunda = ejecutor.submit(reanudar);
			assertThat(new int[]{primera.get(15, TimeUnit.SECONDS), segunda.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(200, 409);
		}
		mvc.perform(get("/api/v1/reportes-seguridad/{id}/historial", reporte).with(seguridad)).andExpect(status().isOk())
				.andExpect(jsonPath("$.eventos.length()").value(3))
				.andExpect(jsonPath("$.eventos[2].tipo").value("REANUDACION_AUTORIZADA"));
	}

	@Test
	void guardaConsumoMedidoYEstimadoEnSuUnidadOriginal() throws Exception {
		String recurso = alta("recursos-ambientales", """
				{"codigo":"AGUA-CONSUMO","nombre":"Agua de proceso","unidad":"m3","activo":true}
				""").path("id").asText();
		String actor = usuarios.findTop2ByReferenciaAutenticacion("operador").getFirst().getId().toString();
		String datos = agregarCampo(consumoEn(recurso, areaPruebas), "responsableId", UUID.randomUUID().toString());
		JsonNode medido = alta("registros-consumo", datos);
		assertThat(medido.path("tipoDato").asText()).isEqualTo("MEDIDO");
		assertThat(medido.path("unidad").asText()).isEqualTo("L");
		assertThat(medido.path("cantidad").decimalValue()).isEqualByComparingTo("125.25");
		assertThat(medido.path("responsableId").asText()).isEqualTo(actor);

		JsonNode estimado = alta("registros-consumo", datos.replace("125.25", "0")
				.replace("medido", "estimado").replace("\"L\"", "\"m3\""));
		assertThat(estimado.path("tipoDato").asText()).isEqualTo("ESTIMADO");
		assertThat(estimado.path("cantidad").decimalValue()).isEqualByComparingTo("0");
		mvc.perform(get("/api/v1/registros-consumo/{id}", medido.path("id").asText()).with(user("operador")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.fuente").value("Medidor línea A"))
				.andExpect(jsonPath("$.periodoInicio").value("2026-11-25T12:00:00Z"));
	}

	@Test
	void validaUnidadTipoPeriodoYPermisosDelConsumoAlCrearYEditar() throws Exception {
		String recurso = alta("recursos-ambientales", """
				{"codigo":"AGUA-VALIDACION","nombre":"Agua","unidad":"m3","activo":true}
				""").path("id").asText();
		String inactivo = alta("recursos-ambientales", """
				{"codigo":"AGUA-INACTIVA","nombre":"Agua inactiva","unidad":"m3","activo":false}
				""").path("id").asText();
		String otraArea = altaArea("Área ajena para consumo");
		altaUsuario("sin-rol-ambiental", areaPruebas, true);
		RequestPostProcessor operador = user("operador");
		String datos = consumoEn(recurso, areaPruebas);
		String id = alta("registros-consumo", datos).path("id").asText();
		enviarAlta("registros-consumo", consumoEn(recurso, otraArea), operador).andExpect(status().isForbidden());
		enviarAlta("registros-consumo", datos, user("sin-rol-ambiental")).andExpect(status().isForbidden());
		enviarAlta("registros-consumo", consumoEn(inactivo, areaPruebas), operador).andExpect(status().isBadRequest());
		enviarAlta("registros-consumo", datos.replace("medido", "calculado"), operador)
				.andExpect(status().isBadRequest());
		enviarAlta("registros-consumo", datos.replace("125.25", "-1"), operador)
				.andExpect(status().isBadRequest());
		enviarAlta("registros-consumo", datos.replace("T13:00", "T11:00"), operador)
				.andExpect(status().isBadRequest());
		mvc.perform(put("/api/v1/registros-consumo/{id}", id).with(operador).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datos.replace("\"L\"", "\"kg\"")))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/registros-consumo/{id}", id).with(operador))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.unidad").value("L"));
	}

	@Test
	void guardaGeneracionDeResiduoYConservaSuDestinoAlCorregirElRegistro() throws Exception {
		String tipo = alta("tipos-residuo", """
				{"codigo":"ALUMINIO","nombre":"Aluminio","unidad":"kg","activo":true}
				""").path("id").asText();
		String actor = usuarios.findTop2ByReferenciaAutenticacion("operador").getFirst().getId().toString();
		String datos = agregarCampo(residuoEn(tipo, areaPruebas), "destinoFinal", "Inventado");
		JsonNode registro = alta("registros-residuo", datos);
		String id = registro.path("id").asText();
		assertThat(registro.path("areaId").asText()).isEqualTo(areaPruebas);
		assertThat(registro.path("tipoId").asText()).isEqualTo(tipo);
		assertThat(registro.path("cantidad").decimalValue()).isEqualByComparingTo("12.5");
		assertThat(registro.path("generadoEn").asText()).isEqualTo("2026-11-25T12:00:00Z");
		assertThat(registro.path("responsableId").asText()).isEqualTo(actor);
		assertThat(registro.path("destinoFinal").isNull()).isTrue();
		jdbc.update("UPDATE registros_residuo SET destino_final = 'Reciclaje' WHERE id = ?", UUID.fromString(id));
		mvc.perform(put("/api/v1/registros-residuo/{id}", id).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.destinoFinal").value("Reciclaje"));
	}

	@Test
	void rechazaGeneracionDeResiduoSinCantidadFechaOUnidadValida() throws Exception {
		String tipo = alta("tipos-residuo", """
				{"codigo":"CARTON","nombre":"Cartón","unidad":"kg","activo":true}
				""").path("id").asText();
		String otraArea = altaArea("Área ajena para residuos");
		RequestPostProcessor operador = user("operador");
		String datos = residuoEn(tipo, areaPruebas);
		enviarAlta("registros-residuo", datos.replace("\"kg\"", "\"g\""), operador)
				.andExpect(status().isBadRequest());
		enviarAlta("registros-residuo", datos.replace("12.5", "0"), operador)
				.andExpect(status().isBadRequest());
		enviarAlta("registros-residuo", datos.replace("\"2026-11-25T12:00:00Z\"", "null"), operador)
				.andExpect(status().isBadRequest());
		enviarAlta("registros-residuo", residuoEn(tipo, otraArea), operador)
				.andExpect(status().isForbidden());
	}

	@Test
	void conservaGeneracionYRegistraHistoriaCompletaDelResiduo() throws Exception {
		String tipo = alta("tipos-residuo", """
				{"codigo":"VIDRIO-SEGUIMIENTO","nombre":"Vidrio","unidad":"kg","activo":true}
				""").path("id").asText();
		String generacion = residuoEn(tipo, areaPruebas);
		String id = alta("registros-residuo", generacion).path("id").asText();
		String actor = usuarios.findTop2ByReferenciaAutenticacion("operador").getFirst().getId().toString();
		RequestPostProcessor operador = user("operador");
		String ruta = "registros-residuo/" + id + "/seguimientos";
		String almacen = """
				{"etapa":"ALMACENAMIENTO","ubicacion":"Contenedor B","ocurridoEn":"2026-11-25T12:30:00Z"}
				""";
		String areaExterna = altaArea("Área externa al seguimiento");
		RequestPostProcessor externo = usuarioDeArea("ambiente-externo-seguimiento", areaExterna, "AMBIENTE");
		enviarAlta(ruta, almacen, externo).andExpect(status().isForbidden());
		enviarAlta(ruta, almacen.replace("12:30", "11:30"), operador).andExpect(status().isBadRequest());
		enviarAlta(ruta, almacen, operador).andExpect(status().isCreated())
				.andExpect(jsonPath("$.responsableId").value(actor));
		enviarAlta(ruta, almacen.replace("12:30", "12:10"), operador).andExpect(status().isBadRequest());
		enviarAlta(ruta, almacen.replace("ALMACENAMIENTO", "TRASLADO"), operador)
				.andExpect(status().isBadRequest());
		enviarAlta(ruta, """
				{"etapa":"TRASLADO","origen":"Contenedor B","ubicacion":"Transportista",
				"ocurridoEn":"2026-11-25T13:00:00Z"}
				""", operador).andExpect(status().isCreated());
		enviarAlta(ruta, """
				{"etapa":"DESTINO_FINAL","ubicacion":"Planta de reciclaje","ocurridoEn":"2026-11-26T16:00:00Z"}
				""", operador).andExpect(status().isCreated());
		enviarAlta(ruta, almacen, operador).andExpect(status().isConflict());
		mvc.perform(put("/api/v1/registros-residuo/{id}", id).with(operador).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(generacion.replace("12.5", "20")))
				.andExpect(status().isConflict());
		mvc.perform(get("/api/v1/" + ruta).with(externo)).andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/" + ruta).with(operador))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[*].etapa").value(
						org.hamcrest.Matchers.contains("ALMACENAMIENTO", "TRASLADO", "DESTINO_FINAL")));
		mvc.perform(get("/api/v1/registros-residuo/{id}", id).with(operador))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.cantidad").value(12.5))
				.andExpect(jsonPath("$.areaId").value(areaPruebas))
				.andExpect(jsonPath("$.destinoFinal").value("Planta de reciclaje"))
				.andExpect(jsonPath("$.fechaDestino").value("2026-11-26"));
	}

	@Test
	void consultaResiduosCombinandoTipoAreaYFechaDeGeneracion() throws Exception {
		String area = altaArea("Área de filtro de residuos");
		String externa = altaArea("Otra área de filtro de residuos");
		RequestPostProcessor ambiente = usuarioDeArea("ambiente-filtros-residuo", area, "AMBIENTE");
		RequestPostProcessor externo = usuarioDeArea("ambiente-otra-area-residuo", externa, "AMBIENTE");
		String tipo = alta("tipos-residuo", """
				{"codigo":"RES-FILTRO","nombre":"Residuos del filtro","unidad":"kg","activo":true}
				""").path("id").asText();
		String otroTipo = alta("tipos-residuo", """
				{"codigo":"RES-OTRO-TIPO","nombre":"Otro tipo","unidad":"kg","activo":true}
				""").path("id").asText();
		String id = altaComo("registros-residuo", residuoEn(tipo, area), ambiente).path("id").asText();
		altaComo("registros-residuo", residuoEn(otroTipo, area), ambiente);
		altaComo("registros-residuo", residuoEn(tipo, externa), externo);
		altaComo("registros-residuo", residuoEn(tipo, area).replace("12:00:00", "13:00:00"), ambiente);
		enviarAlta("registros-residuo/" + id + "/seguimientos", """
				{"etapa":"DESTINO_FINAL","ubicacion":"Reciclaje","ocurridoEn":"2026-11-26T10:00:00Z"}
				""", ambiente).andExpect(status().isCreated());

		String ruta = "/api/v1/registros-residuo/consulta";
		mvc.perform(get(ruta).with(ambiente).param("tipoId", tipo).param("areaId", area)
						.param("desde", "2026-11-25T12:00:00Z").param("hasta", "2026-11-25T13:00:00Z")
						.param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(id))
				.andExpect(jsonPath("$.content[0].destinoFinal").value("Reciclaje"));
		mvc.perform(get(ruta).with(ambiente).param("areaId", externa))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get(ruta).with(ambiente).param("desde", "2026-11-25T13:00:00Z")
						.param("hasta", "2026-11-25T12:00:00Z"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void consultaConsumosYTotalizaConUnidadesCompatiblesEnTodoElConjuntoAutorizado() throws Exception {
		String area = altaArea("Área de filtro de consumo");
		String externa = altaArea("Área externa de filtro de consumo");
		RequestPostProcessor ambiente = usuarioDeArea("ambiente-filtros-consumo", area, "AMBIENTE");
		RequestPostProcessor externo = usuarioDeArea("ambiente-otra-area-consumo", externa, "AMBIENTE");
		String agua = alta("recursos-ambientales", """
				{"codigo":"AGUA-TOTALES","nombre":"Agua totalizada","unidad":"m3","activo":true}
				""").path("id").asText();
		String energia = alta("recursos-ambientales", """
				{"codigo":"ENERGIA-TOTALES","nombre":"Energía totalizada","unidad":"kWh","activo":true}
				""").path("id").asText();
		String datos = consumoEn(agua, area);
		altaComo("registros-consumo", datos, ambiente);
		altaComo("registros-consumo", datos.replace("125.25", "2").replace("\"L\"", "\"m3\"")
				.replace("medido", "estimado"), ambiente);
		altaComo("registros-consumo", datos.replace("T12:00", "T11:00"), ambiente);
		altaComo("registros-consumo", consumoEn(agua, externa), externo);
		altaComo("registros-consumo", consumoEn(energia, area).replace("125.25", "0").replace("\"L\"", "\"Wh\""),
				ambiente);
		jdbc.update("""
				INSERT INTO registros_consumo (id, recurso_id, area_id, cantidad, unidad, periodo_inicio, periodo_fin, tipo_dato)
				VALUES (?, ?, ?, 7, 'kg', timestamptz '2026-11-25T12:00:00Z', timestamptz '2026-11-25T13:00:00Z', 'MEDIDO'),
				       (?, ?, ?, -1, 'L', timestamptz '2026-11-25T12:00:00Z', timestamptz '2026-11-25T13:00:00Z', 'MEDIDO')
				""", UUID.randomUUID(), UUID.fromString(agua), UUID.fromString(area),
				UUID.randomUUID(), UUID.fromString(agua), UUID.fromString(area));

		String ruta = "/api/v1/registros-consumo/consulta";
		JsonNode consulta = deserializar(mvc.perform(get(ruta).with(ambiente).param("recursoId", agua)
						.param("areaId", area).param("desde", "2026-11-25T12:00:00Z").param("hasta", "2026-11-25T13:00:00Z")
						.param("size", "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.registros.content.length()").value(1))
				.andExpect(jsonPath("$.registros.page.totalElements").value(4))
				.andExpect(jsonPath("$.totales.length()").value(1))
				.andExpect(jsonPath("$.totales[0].recursoId").value(agua))
				.andExpect(jsonPath("$.totales[0].unidad").value("m3"))
				.andExpect(jsonPath("$.totales[0].registrosIncluidos").value(2))
				.andExpect(jsonPath("$.totales[0].registrosExcluidos").value(2)));
		JsonNode total = consulta.path("totales").get(0);
		assertThat(total.path("cantidadTotal").decimalValue()).isEqualByComparingTo("2.12525");
		assertThat(total.path("cantidadMedida").decimalValue()).isEqualByComparingTo("0.12525");
		assertThat(total.path("cantidadEstimada").decimalValue()).isEqualByComparingTo("2");

		mvc.perform(get(ruta).with(ambiente).param("recursoId", energia))
				.andExpect(status().isOk()).andExpect(jsonPath("$.totales[0].cantidadTotal").value(0))
				.andExpect(jsonPath("$.totales[0].cantidadEstimada").doesNotExist());
		mvc.perform(get(ruta).with(ambiente).param("areaId", externa))
				.andExpect(status().isOk()).andExpect(jsonPath("$.registros.page.totalElements").value(0))
				.andExpect(jsonPath("$.totales").isEmpty());
		mvc.perform(get(ruta).with(ambiente).param("desde", "2026-11-25T13:00:00Z")
						.param("hasta", "2026-11-25T12:00:00Z"))
				.andExpect(status().isBadRequest());
	}

	private static String consumoEn(String recurso, String area) {
		return """
				{"recursoId":"%s","areaId":"%s","cantidad":125.25,"unidad":"L","tipoDato":"medido",
				"periodoInicio":"2026-11-25T12:00:00Z","periodoFin":"2026-11-25T13:00:00Z","fuente":" Medidor línea A "}
				""".formatted(recurso, area);
	}

	private static String residuoEn(String tipo, String area) {
		return """
				{"tipoId":"%s","areaId":"%s","cantidad":12.5,"unidad":"kg","generadoEn":"2026-11-25T12:00:00Z"}
				""".formatted(tipo, area);
	}

	private static String agregarCampo(String json, String nombre, String valor) {
		String objeto = json.strip();
		return objeto.substring(0, objeto.length() - 1) + ",\"" + nombre + "\":\"" + valor + "\"}";
	}

	@Test
	void protegeViasAlternativasDeEscritura() throws Exception {
		String area = altaArea("Despacho");
		String usuario = altaUsuario("reportante-crud", area, true);
		RequestPostProcessor reportante = user("reportante-crud");
		String id = deserializar(enviarAlta("reportes-seguridad", reporteEn(area), reportante)
				.andExpect(status().isCreated())).path("id").asText();

		enviarAlta("usuarios", "{}", reportante).andExpect(status().isForbidden());
		mvc.perform(put("/api/v1/usuarios/{id}", usuario).with(reportante).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isForbidden());
		mvc.perform(delete("/api/v1/usuarios/{id}", usuario).with(reportante).with(csrf()))
				.andExpect(status().isForbidden());
		mvc.perform(put("/api/v1/reportes-seguridad/{id}", id).with(reportante).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(reporteEn(area)))
				.andExpect(status().isMethodNotAllowed());
		mvc.perform(delete("/api/v1/reportes-seguridad/{id}", id).with(reportante).with(csrf()))
				.andExpect(status().isMethodNotAllowed());
		enviarAlta("adjuntos", "{}", reportante).andExpect(status().isMethodNotAllowed());
		mvc.perform(put("/api/v1/adjuntos/{id}", id).with(reportante).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isMethodNotAllowed());
		mvc.perform(delete("/api/v1/adjuntos/{id}", id).with(reportante).with(csrf()))
				.andExpect(status().isMethodNotAllowed());
	}

	@Test
	void soloUnAdministradorPersistidoAsignaRetiraYGeneraAuditoria() throws Exception {
		String destinatario = altaUsuario("destinatario-rol", areaPruebas, true);
		String actor = usuarios.findTop2ByReferenciaAutenticacion("administrador").getFirst().getId().toString();
		String comando = comandoRol(destinatario, "OPERACION");
		enviarAlta("usuario-roles", comando, user("destinatario-rol").roles("ADMIN"))
				.andExpect(status().isForbidden());
		mvc.perform(post("/api/v1/usuario-roles").with(csrf()).accept(MediaType.APPLICATION_JSON)
						.contentType(MediaType.APPLICATION_JSON).content(comando))
				.andExpect(status().isUnauthorized());

		JsonNode asignacion = deserializar(enviarAlta("usuario-roles",
				comando.strip().replace("}", ",\"asignadoPor\":\"" + destinatario
						+ "\",\"asignadoEn\":\"2000-01-01T00:00:00Z\"}"),
				httpBasic("administrador", "clave-de-prueba"))
				.andExpect(status().isCreated()));
		String id = asignacion.path("id").asText();
		assertThat(asignacion.path("asignadoPor").asText()).isEqualTo(actor);
		assertThat(Instant.parse(asignacion.path("asignadoEn").asText())).isAfter(Instant.parse("2000-01-01T00:00:00Z"));
		enviarAlta("usuario-roles", comando, user("administrador")).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/turnos").with(user("destinatario-rol"))).andExpect(status().isOk());

		RequestPostProcessor admin = user("administrador");
		JsonNode retiro = deserializar(mvc.perform(post("/api/v1/usuario-roles/{id}/retiro", id).with(admin).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.retiradoPor").value(actor)));
		mvc.perform(post("/api/v1/usuario-roles/{id}/retiro", id).with(admin).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.retiradoEn").value(retiro.path("retiradoEn").asText()));
		mvc.perform(get("/api/v1/turnos").with(user("destinatario-rol"))).andExpect(status().isForbidden());

		String auditor = altaUsuario("auditor-roles", areaPruebas, true);
		asignarRol(auditor, "AUDITORIA");
		JsonNode historial = deserializar(mvc.perform(get("/api/v1/auditoria-cambios")
						.param("size", "100").with(user("auditor-roles")))
				.andExpect(status().isOk()));
		var cambios = StreamSupport.stream(historial.path("content").spliterator(), false)
				.filter(nodo -> id.equals(nodo.path("registroId").asText())).toList();
		assertThat(cambios).extracting(nodo -> nodo.path("accion").asText())
				.containsExactlyInAnyOrder("ASIGNAR_ROL", "RETIRAR_ROL");
		assertThat(cambios).allSatisfy(cambio -> {
			assertThat(cambio.path("usuarioId").asText()).isEqualTo(actor);
			assertThat(cambio.path("valoresNuevos").path("usuarioAfectadoId").asText()).isEqualTo(destinatario);
			assertThat(cambio.path("valoresNuevos").path("rolCodigo").asText()).isEqualTo("OPERACION");
			assertThat(cambio.path("ocurridoEn").asText()).isNotBlank();
		});
		mvc.perform(get("/api/v1/usuario-roles").with(user("auditor-roles"))).andExpect(status().isForbidden());
		enviarAlta("roles", "{}", admin).andExpect(status().isMethodNotAllowed());
		enviarAlta("auditoria-cambios", "{}", admin).andExpect(status().isMethodNotAllowed());
		mvc.perform(put("/api/v1/usuario-roles/{id}", id).with(admin).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(comando))
				.andExpect(status().isMethodNotAllowed());
		mvc.perform(delete("/api/v1/usuario-roles/{id}", id).with(admin).with(csrf()))
				.andExpect(status().isMethodNotAllowed());
	}

	@Test
	void dosAsignacionesConcurrentesDejanUnaSolaVigente() throws Exception {
		String destinatario = altaUsuario("concurrencia", areaPruebas, true);
		String comando = comandoRol(destinatario, "AMBIENTE");
		CyclicBarrier inicio = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<Integer> asignar = () -> {
				inicio.await(10, TimeUnit.SECONDS);
				return enviarAlta("usuario-roles", comando, user("administrador"))
						.andReturn().getResponse().getStatus();
			};
			var primera = ejecutor.submit(asignar);
			var segunda = ejecutor.submit(asignar);
			assertThat(new int[]{primera.get(15, TimeUnit.SECONDS), segunda.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(201, 409);
		}
	}

	@Test
	void revierteLaAsignacionCuandoFallaSuAuditoria() throws Exception {
		String destinatario = altaUsuario("rollback-auditoria", areaPruebas, true);
		jdbc.execute("""
				ALTER TABLE auditoria_cambios ADD CONSTRAINT prueba_rechazar_auditoria
				CHECK ((valores_nuevos ->> 'usuarioAfectadoId') IS DISTINCT FROM '%s') NOT VALID
				""".formatted(destinatario));
		try {
			enviarAlta("usuario-roles", comandoRol(destinatario, "OPERACION"), user("administrador"))
					.andExpect(status().isBadRequest());
			mvc.perform(get("/api/v1/turnos").with(user("rollback-auditoria")))
					.andExpect(status().isForbidden());
			assertThat(jdbc.queryForObject("SELECT count(*) FROM usuario_roles WHERE usuario_id = ?", Long.class,
					UUID.fromString(destinatario))).isZero();
		} finally {
			jdbc.execute("ALTER TABLE auditoria_cambios DROP CONSTRAINT prueba_rechazar_auditoria");
		}
	}

	@Test
	void migracionConservaAsignacionesAnterioresSinConcederPermisos() {
		String esquema = "roles_legacy_" + UUID.randomUUID().toString().replace("-", "");
		var migraciones = Flyway.configure()
				.dataSource(dataSource)
				.schemas(esquema).defaultSchema(esquema)
				.locations("classpath:db/migration");
		try {
		migraciones.target(MigrationVersion.fromVersion("2")).load().migrate();
		UUID usuario = UUID.randomUUID();
		UUID rol = UUID.randomUUID();
		jdbc.update("INSERT INTO " + esquema + ".usuarios (id, activo) VALUES (?, true)", usuario);
		jdbc.update("INSERT INTO " + esquema + ".roles (id, codigo) VALUES (?, 'ADMIN')", rol);
		for (int i = 0; i < 2; i++) {
			jdbc.update("""
					INSERT INTO %s.usuario_roles (id, usuario_id, rol_id, asignado_en)
					VALUES (?, ?, ?, current_timestamp)
					""".formatted(esquema), UUID.randomUUID(), usuario, rol);
		}

		migraciones.target(MigrationVersion.LATEST).load().migrate();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM " + esquema + ".usuario_roles", Long.class)).isEqualTo(2);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM %s.usuario_roles WHERE retirado_en IS NULL
				""".formatted(esquema), Long.class)).isZero();
		} finally {
			jdbc.execute("DROP SCHEMA IF EXISTS " + esquema + " CASCADE");
		}
	}

	@Test
	void creaOrdenBorradorConDatosDelServidorYLaConsultaPorArea() throws Exception {
		String area = altaArea("Área para alta de borrador");
		String autor = altaUsuario("supervisor-alta-borrador", area, true);
		String otraCuenta = altaUsuario("otra-cuenta-orden", area, true);
		asignarRol(autor, "SUPERVISION_PRODUCCION");
		var supervisor = user("supervisor-alta-borrador");
		var operador = usuarioDeArea("operador-lectura-borrador", area, "OPERACION");
		var supervisorAjeno = usuarioDeArea("supervisor-ajeno-borrador", areaPruebas, "SUPERVISION_PRODUCCION");
		String version = altaVersionParaOrden(true);
		String idEnviado = UUID.randomUUID().toString();
		Instant antes = Instant.now().truncatedTo(ChronoUnit.MICROS);
		var resultado = enviarAlta("ordenes-produccion", """
				{"areaId":"%s","versionId":"%s","cantidadObjetivo":12.5,"fechaObjetivo":"2026-12-15",
				 "id":"%s","codigo":"CODIGO-CLIENTE","estado":"PROGRAMADA","creadoPor":"%s",
				 "creadoEn":"2000-01-01T00:00:00Z","lineaId":"%s"}
				""".formatted(area, version, idEnviado, otraCuenta, UUID.randomUUID()), supervisor)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.areaId").value(area))
				.andExpect(jsonPath("$.versionId").value(version))
				.andExpect(jsonPath("$.cantidadObjetivo").value(12.5))
				.andExpect(jsonPath("$.fechaObjetivo").value("2026-12-15"))
				.andExpect(jsonPath("$.estado").value("BORRADOR"))
				.andExpect(jsonPath("$.creadoPor").value(autor))
				.andExpect(jsonPath("$.lineaId").isEmpty());
		var borrador = deserializar(resultado);
		String id = borrador.path("id").asText();
		assertThat(UUID.fromString(id).toString()).isEqualTo(id).isNotEqualTo(idEnviado);
		assertThat(borrador.path("codigo").asText()).matches("OP-[0-9]{6,}");
		assertThat(Instant.parse(borrador.path("creadoEn").asText())).isBetween(antes, Instant.now());
		String ruta = "/api/v1/ordenes-produccion/" + id;
		resultado.andExpect(header().string("Location", "http://localhost" + ruta));
		assertThat(deserializar(mvc.perform(get(ruta).with(operador)).andExpect(status().isOk())))
				.isEqualTo(borrador);
		mvc.perform(get("/api/v1/ordenes-produccion").with(operador))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(id));
		mvc.perform(get(ruta).with(supervisorAjeno)).andExpect(status().isNotFound());
	}

	@Test
	void altaDesdeElFormularioConservaElDecimalExactoYRespetaRolYArea() throws Exception {
		String area = altaArea("Área de alta desde React");
		String otraArea = altaArea("Área ajena al alta desde React");
		var supervisor = usuarioDeArea("supervisor-alta-react", area, "SUPERVISION_PRODUCCION");
		var operario = usuarioDeArea("operario-alta-react", area, "OPERACION");
		var ajeno = usuarioDeArea("supervisor-ajeno-alta-react", otraArea, "SUPERVISION_PRODUCCION");
		String cantidad = "1234567890123456.0001234567890123456789";
		String datos = """
				{"areaId":"%s","versionId":"%s","cantidadObjetivo":"%s","fechaObjetivo":"2026-12-15"}
				""".formatted(area, altaVersionParaOrden(true), cantidad);

		enviarAlta("ordenes-produccion", datos, operario).andExpect(status().isForbidden());
		enviarAlta("ordenes-produccion", datos, ajeno).andExpect(status().isForbidden());
		var guardada = altaComo("ordenes-produccion", datos, supervisor);
		UUID id = UUID.fromString(guardada.path("id").asText());
		assertThat(guardada.path("cantidadObjetivoExacta").asText()).isEqualTo(cantidad);
		assertThat(jdbc.queryForObject("SELECT cantidad_objetivo FROM ordenes_produccion WHERE id = ?", BigDecimal.class, id))
				.isEqualByComparingTo(cantidad);
		jdbc.update("UPDATE areas SET activo = false WHERE id = ?", UUID.fromString(area));
		enviarAlta("ordenes-produccion", datos, supervisor).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("El área de producción debe estar activa."));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ordenes_produccion WHERE area_id = ?",
				Long.class, UUID.fromString(area))).isEqualTo(1L);
		mvc.perform(get("/ordenes-produccion/{id}", id).with(supervisor))
				.andExpect(status().isOk()).andExpect(forwardedUrl("/ordenes-produccion/detalle.html"));
		mvc.perform(get("/api/v1/ordenes-produccion/{id}", id).with(supervisor))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.codigo").value(guardada.path("codigo").asText()))
				.andExpect(jsonPath("$.cantidadObjetivoExacta").value(cantidad))
				.andExpect(jsonPath("$.estado").value("BORRADOR"));
		mvc.perform(get("/api/v1/ordenes-produccion").with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].cantidadObjetivoExacta").value(cantidad));
	}

	@Test
	void altaDeOrdenRevalidaElRolRetiradoMientrasEsperaElArea() throws Exception {
		String area = altaArea("Área bloqueada durante el alta de orden");
		String usuario = altaUsuario("supervisor-revocado-alta-orden", area, true);
		String asignacion = asignarRol(usuario, "SUPERVISION_PRODUCCION").path("id").asText();
		var supervisor = user("supervisor-revocado-alta-orden");
		String datos = datosAltaOrden(area, altaVersionParaOrden(true));
		try (var ejecutor = Executors.newSingleThreadExecutor(); var conexion = jdbc.getDataSource().getConnection()) {
			conexion.setAutoCommit(false);
			int bloqueador;
			try (var sentencia = conexion.prepareStatement("SELECT pg_backend_pid() FROM areas WHERE id = ? FOR UPDATE")) {
				sentencia.setObject(1, UUID.fromString(area));
				try (var filas = sentencia.executeQuery()) {
					assertThat(filas.next()).isTrue();
					bloqueador = filas.getInt(1);
				}
			}
			try {
				var alta = ejecutor.submit(() -> enviarAlta("ordenes-produccion", datos, supervisor)
						.andReturn().getResponse().getStatus());
				esperarBloqueoPostgresql(bloqueador, "areas");
				mvc.perform(post("/api/v1/usuario-roles/{id}/retiro", asignacion)
						.with(user("administrador")).with(csrf())).andExpect(status().isOk());
				conexion.rollback();
				assertThat(alta.get(10, TimeUnit.SECONDS)).isEqualTo(403);
			} finally {
				conexion.rollback();
			}
		}
		enviarAlta("ordenes-produccion", datos, supervisor).andExpect(status().isForbidden());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ordenes_produccion WHERE area_id = ?",
				Long.class, UUID.fromString(area))).isZero();
	}

	@Test
	void rechazaAltasDeOrdenInvalidasSinPersistirBorradores() throws Exception {
		String area = altaArea("Área para validación de órdenes");
		var supervisor = usuarioDeArea("supervisor-orden-invalida", area, "SUPERVISION_PRODUCCION");
		String version = altaVersionParaOrden(true);
		String versionInactiva = altaVersionParaOrden(false);
		String versionSinProducto = alta("versiones-producto", "{\"version\":1}").path("id").asText();
		var datosValidos = jsonMapper.createObjectNode()
				.put("areaId", area)
				.put("versionId", version)
				.put("cantidadObjetivo", 12.5)
				.put("fechaObjetivo", "2026-12-15");
		for (String campo : List.of("areaId", "versionId", "cantidadObjetivo", "fechaObjetivo")) {
			var incompleto = datosValidos.deepCopy();
			incompleto.remove(campo);
			enviarAlta("ordenes-produccion", incompleto.toString(), supervisor).andExpect(status().isBadRequest());
		}
		for (var invalido : List.of(datosValidos.deepCopy().put("cantidadObjetivo", 0),
				datosValidos.deepCopy().put("cantidadObjetivo", -1),
				datosValidos.deepCopy().put("fechaObjetivo", "2026-13-01"))) {
			enviarAlta("ordenes-produccion", invalido.toString(), supervisor).andExpect(status().isBadRequest());
		}
		enviarAlta("ordenes-produccion", datosAltaOrden(area, UUID.randomUUID().toString()), supervisor)
				.andExpect(status().isNotFound());
		for (String sinProductoActivo : List.of(versionSinProducto, versionInactiva)) {
			enviarAlta("ordenes-produccion", datosAltaOrden(area, sinProductoActivo), supervisor)
					.andExpect(status().isBadRequest());
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ordenes_produccion WHERE area_id = ?", Long.class,
				UUID.fromString(area))).isZero();
	}

	@Test
	void generaIdentificadoresYCodigosDistintosParaAltasConcurrentesDeOrdenes() throws Exception {
		record Solicitud(RequestPostProcessor supervisor, String datos) {}
		String area = altaArea("Área para altas concurrentes de órdenes");
		var primerSupervisor = usuarioDeArea("supervisor-orden-concurrente-1", area, "SUPERVISION_PRODUCCION");
		var segundoSupervisor = usuarioDeArea("supervisor-orden-concurrente-2", area, "SUPERVISION_PRODUCCION");
		var altas = List.of(new Solicitud(primerSupervisor, datosAltaOrden(area, altaVersionParaOrden(true))),
				new Solicitud(segundoSupervisor, datosAltaOrden(area, altaVersionParaOrden(true))));
		CyclicBarrier barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var solicitudes = ejecutor.invokeAll(altas.stream()
					.<java.util.concurrent.Callable<JsonNode>>map(solicitud -> () -> {
						barrera.await(10, TimeUnit.SECONDS);
						return altaComo("ordenes-produccion", solicitud.datos(), solicitud.supervisor());
					}).toList(), 15, TimeUnit.SECONDS);
			var guardadas = List.of(solicitudes.get(0).get(), solicitudes.get(1).get());
			assertThat(guardadas).extracting(orden -> UUID.fromString(orden.path("id").asText()))
					.doesNotHaveDuplicates();
			assertThat(guardadas).extracting(orden -> orden.path("codigo").asText())
					.allMatch(codigo -> codigo.matches("OP-[0-9]{6,}")).doesNotHaveDuplicates();
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ordenes_produccion WHERE area_id = ?", Long.class,
				UUID.fromString(area))).isEqualTo(2L);
	}

	@Test
	void protegeDatosReservadosAlEditarUnaOrdenBorrador() throws Exception {
		String area = altaArea("Área para edición de borrador");
		String otraArea = altaArea("Área ajena para edición de borrador");
		String otraCuenta = altaUsuario("cuenta-ajena-edicion-orden", otraArea, true);
		var supervisor = usuarioDeArea("supervisor-edicion-borrador", area, "SUPERVISION_PRODUCCION");
		var creada = altaComo("ordenes-produccion", datosAltaOrden(area, altaVersionParaOrden(true)), supervisor);
		String ruta = "/api/v1/ordenes-produccion/" + creada.path("id").asText();
		var editada = deserializar(mvc.perform(put(ruta).with(supervisor).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"id":"%s","areaId":"%s","codigo":"OTRO-CODIGO","estado":"PROGRAMADA",
								 "creadoPor":"%s","creadoEn":"2000-01-01T00:00:00Z"}
								""".formatted(UUID.randomUUID(), otraArea, otraCuenta)))
				.andExpect(status().isOk()));
		assertThat(editada).isEqualTo(creada);
		assertThat(deserializar(mvc.perform(get(ruta).with(supervisor)).andExpect(status().isOk())))
				.isEqualTo(creada);
	}

	@Test
	void protegeLaProgramacionEnElPutGeneralYPreservaLosDatosAlEditarPrioridad() throws Exception {
		String origen = altaLineaPersonal("Línea de origen de la orden programada");
		String destino = altaLineaPersonal("Línea de destino de la orden programada");
		String orden = guardarOrdenProgramada(origen);
		String turno = alta("turnos", """
				{"nombre":"Turno de orden trasladada","inicio":"08:00:00","fin":"16:00:00"}
				""").path("id").asText();
		String programador = altaUsuario("programador-orden-trasladada", areaPruebas, true);
		String inicio = "2026-12-14T12:00:00Z";
		String fin = "2026-12-14T20:00:00Z";
		String programadoEn = "2026-12-10T15:00:00Z";
		jdbc.update("""
				UPDATE ordenes_produccion
				SET prioridad = 'ALTA', turno_id = ?, inicio_programado = ?, fin_programado = ?,
				    programado_por = ?, programado_en = ?
				WHERE id = ?
				""", UUID.fromString(turno), Timestamp.from(Instant.parse(inicio)), Timestamp.from(Instant.parse(fin)),
				UUID.fromString(programador), Timestamp.from(Instant.parse(programadoEn)), UUID.fromString(orden));

		String ruta = "/api/v1/ordenes-produccion/" + orden;
		var operador = user("operador");
		mvc.perform(put(ruta).with(operador).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosTrasladoOrden(destino)))
				.andExpect(status().isConflict());
		var conservada = deserializar(mvc.perform(get(ruta).with(operador))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.lineaId").value(origen))
				.andExpect(jsonPath("$.areaId").value(areaPruebas))
				.andExpect(jsonPath("$.estado").value("PROGRAMADA"))
				.andExpect(jsonPath("$.prioridad").value("ALTA"))
				.andExpect(jsonPath("$.turnoId").value(turno))
				.andExpect(jsonPath("$.inicioProgramado").value(inicio))
				.andExpect(jsonPath("$.finProgramado").value(fin))
				.andExpect(jsonPath("$.programadoPor").value(programador))
				.andExpect(jsonPath("$.programadoEn").value(programadoEn)));
		var sinPrioridad = deserializar(mvc.perform(put(ruta).with(operador).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"prioridad\":null}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.prioridad").isEmpty()));
		for (String campo : List.of("lineaId", "turnoId", "inicioProgramado", "finProgramado",
				"programadoPor", "programadoEn")) {
			assertThat(sinPrioridad.path(campo)).isEqualTo(conservada.path(campo));
		}
		assertThat(deserializar(mvc.perform(get(ruta).with(operador)).andExpect(status().isOk())))
				.isEqualTo(sinPrioridad);
	}

	@Test
	void permiteCambiarAreaDeUnaLineaSoloSiNoTieneOrdenes() throws Exception {
		String areaOriginal = altaArea("Área original de líneas trasladables");
		String areaDestino = altaArea("Área de destino de líneas trasladables");
		String cuenta = altaComo("usuarios", """
				{"nombre":"Responsable de líneas trasladables","referenciaAutenticacion":"responsable-traslado-linea",
				 "activo":true,"areasIds":["%s","%s"]}
				""".formatted(areaOriginal, areaDestino), user("administrador")).path("id").asText();
		asignarRol(cuenta, "RESPONSABLE_MANTENIMIENTO");
		asignarRol(cuenta, "SUPERVISION_PRODUCCION");
		var responsable = user("responsable-traslado-linea");
		String datosLinea = """
				{"nombre":"%s","areaId":"%s","activo":true}
				""";
		String ocupada = altaComo("lineas", datosLinea.formatted("Línea con orden", areaOriginal), responsable)
				.path("id").asText();
		String libre = altaComo("lineas", datosLinea.formatted("Línea sin órdenes", areaOriginal), responsable)
				.path("id").asText();
		String orden = guardarOrdenProgramada(ocupada);

		mvc.perform(put("/api/v1/lineas/{id}", ocupada).with(responsable).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(datosLinea.formatted("Línea con orden", areaDestino)))
				.andExpect(status().isConflict());
		mvc.perform(get("/api/v1/lineas/{id}", ocupada).with(responsable))
				.andExpect(status().isOk()).andExpect(jsonPath("$.areaId").value(areaOriginal));
		mvc.perform(get("/api/v1/ordenes-produccion/{id}", orden).with(responsable))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.areaId").value(areaOriginal))
				.andExpect(jsonPath("$.lineaId").value(ocupada));

		mvc.perform(put("/api/v1/lineas/{id}", libre).with(responsable).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(datosLinea.formatted("Línea sin órdenes", areaDestino)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.areaId").value(areaDestino));
		mvc.perform(get("/api/v1/lineas/{id}", libre).with(responsable))
				.andExpect(status().isOk()).andExpect(jsonPath("$.areaId").value(areaDestino));
	}

	@Test
	void permiteAbrirElDetalleSoloConUnRolYUnAreaAutorizados() throws Exception {
		String area = altaArea("Área del detalle de órdenes");
		String otraArea = altaArea("Área ajena al detalle de órdenes");
		var supervisor = usuarioDeArea("supervisor-detalle-ordenes", area, "SUPERVISION_PRODUCCION");
		var operador = usuarioDeArea("operador-detalle-ordenes", area, "OPERACION");
		var ajeno = usuarioDeArea("operador-detalle-ajeno", otraArea, "OPERACION");
		var personal = usuarioDeArea("personal-detalle-ordenes", area, "PERSONAL");
		var orden = altaComo("ordenes-produccion", datosAltaOrden(area, altaVersionParaOrden(true)), supervisor);
		String id = orden.path("id").asText();
		String detalle = "/api/v1/ordenes-produccion/{id}";
		String listado = "/api/v1/ordenes-produccion";

		for (var autorizado : List.of(supervisor, operador)) {
			mvc.perform(get(listado).with(autorizado))
					.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(id));
			mvc.perform(get(detalle, id).with(autorizado))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.codigo").value(orden.path("codigo").asText()))
					.andExpect(jsonPath("$.productoNombre").value("Producto de orden de prueba"));
		}
		mvc.perform(get(listado).with(ajeno))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get(detalle, id).with(ajeno))
				.andExpect(status().isNotFound());
		mvc.perform(get(detalle, UUID.randomUUID()).with(supervisor))
				.andExpect(status().isNotFound());
		mvc.perform(get(detalle, id).with(personal)).andExpect(status().isForbidden());
		mvc.perform(get(detalle, id)).andExpect(status().isUnauthorized());

		mvc.perform(get("/ordenes-produccion/{id}", id).with(operador))
				.andExpect(status().isOk()).andExpect(forwardedUrl("/ordenes-produccion/detalle.html"));
		mvc.perform(get("/ordenes-produccion/detalle.js").with(operador))
				.andExpect(status().isOk()).andExpect(content().string(containsString("function mostrarOrden")));
	}

	@Test
	void buscaUnaOrdenPorCodigoExactoOUuidDentroDelArea() throws Exception {
		String area = altaArea("Área de búsqueda de órdenes");
		String otraArea = altaArea("Área fuera de la búsqueda de órdenes");
		var supervisor = usuarioDeArea("supervisor-busqueda-ordenes", area, "SUPERVISION_PRODUCCION");
		var ajeno = usuarioDeArea("supervisor-busqueda-ajeno", otraArea, "SUPERVISION_PRODUCCION");
		String version = altaVersionParaOrden(true);
		var orden = altaComo("ordenes-produccion", datosAltaOrden(area, version), supervisor);
		String codigo = orden.path("codigo").asText();
		String id = orden.path("id").asText();
		String ruta = "/api/v1/ordenes-produccion";
		for (String identificador : List.of(" " + codigo.toLowerCase(Locale.ROOT) + " ", id)) {
			mvc.perform(get(ruta).with(supervisor).param("identificador", identificador))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.page.totalElements").value(1))
					.andExpect(jsonPath("$.content[0].id").value(id));
			mvc.perform(get(ruta).with(ajeno).param("identificador", identificador))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.content").isEmpty())
					.andExpect(jsonPath("$.page.totalElements").value(0));
		}
		for (String identificador : List.of(codigo.substring(0, codigo.length() - 1), UUID.randomUUID().toString())) {
			mvc.perform(get(ruta).with(supervisor).param("identificador", identificador))
					.andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
		}
	}

	@Test
	void buscaCodigosHistoricosConFormatoUuidRespetandoLaPrioridadYElArea() throws Exception {
		String area = altaArea("Área con códigos de orden en formato UUID");
		String otraArea = altaArea("Área con un UUID coincidente");
		var supervisor = usuarioDeArea("supervisor-codigo-uuid", area, "SUPERVISION_PRODUCCION");
		var ajeno = usuarioDeArea("supervisor-codigo-uuid-ajeno", otraArea, "SUPERVISION_PRODUCCION");
		UUID codigoSinOrden = UUID.randomUUID();
		UUID codigoConOrdenAjena = UUID.randomUUID();
		UUID legadoSinColision = UUID.randomUUID();
		UUID legadoConColision = UUID.randomUUID();
		String insertar = """
				INSERT INTO ordenes_produccion (id, codigo, area_id, estado)
				VALUES (?, ?, ?::uuid, ?)
				""";
		jdbc.update(insertar, legadoSinColision, codigoSinOrden.toString(), area, "PROGRAMADA");
		jdbc.update(insertar, legadoConColision, codigoConOrdenAjena.toString(), area, "PROGRAMADA");
		jdbc.update(insertar, codigoConOrdenAjena, "OP-UUID-DE-OTRA-AREA", otraArea, "BORRADOR");

		String ruta = "/api/v1/ordenes-produccion";
		mvc.perform(get(ruta).with(supervisor).param("identificador", codigoSinOrden.toString().toUpperCase(Locale.ROOT)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(legadoSinColision.toString()));
		mvc.perform(get(ruta).with(ajeno).param("identificador", codigoSinOrden.toString()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get(ruta).with(supervisor).param("identificador", codigoConOrdenAjena.toString()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(legadoConColision.toString()));
		mvc.perform(get(ruta).with(ajeno).param("identificador", codigoConOrdenAjena.toString()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(codigoConOrdenAjena.toString()));

		jdbc.update(insertar, codigoSinOrden, "OP-UUID-DE-LA-MISMA-AREA", area, "BORRADOR");
		mvc.perform(get(ruta).with(supervisor).param("identificador", codigoSinOrden.toString()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(codigoSinOrden.toString()));
		mvc.perform(get(ruta).with(supervisor).param("identificador", codigoSinOrden.toString())
						.param("estado", "PROGRAMADA"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
	}

	@Test
	void prefiereElCodigoLiteralYDetectaAmbiguedadesSoloEntreOrdenesVisibles() throws Exception {
		String area = altaArea("Área de códigos históricos");
		String otraArea = altaArea("Área ajena de códigos históricos");
		var supervisor = usuarioDeArea("supervisor-codigos-historicos", area, "SUPERVISION_PRODUCCION");
		UUID mayusculas = UUID.randomUUID();
		UUID minusculas = UUID.randomUUID();
		UUID varianteVisible = UUID.randomUUID();
		String insertar = """
				INSERT INTO ordenes_produccion (id, codigo, area_id, estado)
				VALUES (?, ?, ?::uuid, ?)
				""";
		jdbc.update(insertar, mayusculas, "QA-LEGADO", area, "BORRADOR");
		jdbc.update(insertar, minusculas, "qa-legado", area, "PROGRAMADA");
		jdbc.update(insertar, varianteVisible, "legado-regional", area, "BORRADOR");
		jdbc.update(insertar, UUID.randomUUID(), "LEGADO-REGIONAL", otraArea, "BORRADOR");

		String ruta = "/api/v1/ordenes-produccion";
		mvc.perform(get(ruta).with(supervisor).param("identificador", "QA-LEGADO"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(mayusculas.toString()));
		mvc.perform(get(ruta).with(supervisor).param("identificador", "qa-legado"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(minusculas.toString()));
		mvc.perform(get(ruta).with(supervisor).param("identificador", "Qa-LeGaDo"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("mayúsculas y minúsculas exactas")));
		mvc.perform(get(ruta).with(supervisor).param("identificador", "QA-LEGADO").param("estado", "PROGRAMADA"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
		mvc.perform(get(ruta).with(supervisor).param("identificador", "LEGADO-REGIONAL"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(varianteVisible.toString()));
	}

	@Test
	void combinaLosFiltrosAntesDePaginarYAplicaLosLimitesDeFecha() throws Exception {
		String area = altaArea("Área de filtros de órdenes");
		String otraArea = altaArea("Área ajena de filtros de órdenes");
		var supervisor = usuarioDeArea("supervisor-filtros-ordenes", area, "SUPERVISION_PRODUCCION");
		var mantenimiento = usuarioDeArea("mantenimiento-filtros-ordenes", area, "RESPONSABLE_MANTENIMIENTO");
		String linea = altaComo("lineas", """
				{"nombre":"Línea para filtros","areaId":"%s","activo":true}
				""".formatted(area), mantenimiento).path("id").asText();
		String version = altaVersionParaOrden(true);
		String otraVersion = altaVersionParaOrden(true);
		UUID producto = jdbc.queryForObject("SELECT producto_id FROM versiones_producto WHERE id = ?",
				UUID.class, UUID.fromString(version));
		String insertar = """
				INSERT INTO ordenes_produccion (id, codigo, area_id, version_id, linea_id, estado, prioridad, fecha_objetivo)
				VALUES (?, ?, ?::uuid, ?::uuid, ?::uuid, ?, ?, ?::date)
				""";
		jdbc.update(insertar, UUID.randomUUID(), "FILTRO-01", area, version, linea, "BORRADOR", "MUY_ALTA", "2026-12-15");
		jdbc.update(insertar, UUID.randomUUID(), "FILTRO-02", area, version, linea, "BORRADOR", "MUY  ALTA", "2026-12-16");
		jdbc.update(insertar, UUID.randomUUID(), "FILTRO-03", area, version, linea, "BORRADOR", "MUY_ALTA", "2026-12-14");
		jdbc.update(insertar, UUID.randomUUID(), "FILTRO-04", area, version, linea, "BORRADOR", "MUY_ALTA", "2026-12-17");
		jdbc.update(insertar, UUID.randomUUID(), "FILTRO-05", area, version, linea, "PROGRAMADA", "MUY_ALTA", "2026-12-15");
		jdbc.update(insertar, UUID.randomUUID(), "FILTRO-06", area, version, null, "BORRADOR", "MUY_ALTA", "2026-12-15");
		jdbc.update(insertar, UUID.randomUUID(), "FILTRO-07", area, otraVersion, linea, "BORRADOR", "MUY_ALTA", "2026-12-15");
		jdbc.update(insertar, UUID.randomUUID(), "FILTRO-08", area, version, linea, "BORRADOR", "Normal", "2026-12-15");
		jdbc.update(insertar, UUID.randomUUID(), "FILTRO-09", otraArea, version, null, "BORRADOR", "MUY_ALTA", "2026-12-15");

		String ruta = "/api/v1/ordenes-produccion";
		for (int pagina = 0; pagina < 2; pagina++) {
			mvc.perform(get(ruta).with(supervisor).param("estado", "borrador")
						.param("productoId", producto.toString()).param("lineaId", linea).param("prioridad", " Muy alta ")
						.param("fechaObjetivoDesde", "2026-12-15").param("fechaObjetivoHasta", "2026-12-16")
						.param("sort", "codigo").param("page", Integer.toString(pagina)).param("size", "1"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.page.totalElements").value(2))
					.andExpect(jsonPath("$.page.totalPages").value(2))
					.andExpect(jsonPath("$.content[0].codigo").value("FILTRO-0" + (pagina + 1)));
		}
		mvc.perform(get(ruta).with(supervisor).param("identificador", "FILTRO-01")
					.param("prioridad", "muy_alta").param("page", Integer.toString(Integer.MAX_VALUE)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.page.totalPages").value(1));
		mvc.perform(get(ruta).with(supervisor).param("identificador", "FILTRO-01")
					.param("fechaObjetivoHasta", "2026-12-14"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
		mvc.perform(get(ruta).with(supervisor).param("fechaObjetivoDesde", "2026-12-16")
					.param("fechaObjetivoHasta", "2026-12-15"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").isNotEmpty());
		mvc.perform(get(ruta).with(supervisor).param("fechaObjetivoDesde", "2026-02-30"))
				.andExpect(status().isBadRequest());
		mvc.perform(get(ruta).with(supervisor).param("productoId", "sin-uuid"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void listaNombresDeCatalogoYPaginaSoloLasOrdenesDelArea() throws Exception {
		String area = altaArea("Área del listado de órdenes");
		String otraArea = altaArea("Área fuera del listado de órdenes");
		var supervisor = usuarioDeArea("supervisor-listado-ordenes", area, "SUPERVISION_PRODUCCION");
		var supervisorAjeno = usuarioDeArea("supervisor-listado-ajeno", otraArea, "SUPERVISION_PRODUCCION");
		var mantenimiento = usuarioDeArea("mantenimiento-listado-ordenes", area, "RESPONSABLE_MANTENIMIENTO");
		String linea = altaComo("lineas", """
				{"nombre":"Línea del listado","areaId":"%s","activo":true}
				""".formatted(area), mantenimiento).path("id").asText();
		String version = altaVersionParaOrden(true);
		var conLinea = altaComo("ordenes-produccion", datosAltaOrden(area, version), supervisor);
		var sinLinea = altaComo("ordenes-produccion", datosAltaOrden(area, version), supervisor);
		var ajena = altaComo("ordenes-produccion", datosAltaOrden(otraArea, version), supervisorAjeno);
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", conLinea.path("id").asText()).with(supervisor).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosTrasladoOrden(linea)))
				.andExpect(status().isOk());

		String listado = "/api/v1/ordenes-produccion";
		mvc.perform(get(listado).param("sort", "codigo", "id").param("size", "1").with(supervisor))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(2))
				.andExpect(jsonPath("$.page.totalPages").value(2))
				.andExpect(jsonPath("$.content[0].id").value(conLinea.path("id").asText()))
				.andExpect(jsonPath("$.content[0].codigo").value(conLinea.path("codigo").asText()))
				.andExpect(jsonPath("$.content[0].versionId").value(version))
				.andExpect(jsonPath("$.content[0].productoNombre").value("Producto de orden de prueba"))
				.andExpect(jsonPath("$.content[0].lineaId").value(linea))
				.andExpect(jsonPath("$.content[0].lineaNombre").value("Línea del listado"))
				.andExpect(jsonPath("$.content[0].cantidadObjetivo").value(12.5))
				.andExpect(jsonPath("$.content[0].fechaObjetivo").value("2026-12-15"));
		mvc.perform(get(listado).param("sort", "codigo", "id").param("size", "1").param("page", "1").with(supervisor))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(2))
				.andExpect(jsonPath("$.content[0].id").value(sinLinea.path("id").asText()))
				.andExpect(jsonPath("$.content[0].lineaNombre").value(nullValue()));
		mvc.perform(get(listado).with(supervisorAjeno))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(ajena.path("id").asText()));
	}

	@Test
	void aplicaRolYAreaATotalesIdentificadoresYEscrituras() throws Exception {
		String areaPropia = altaArea("Área de órdenes propia");
		String otraArea = altaArea("Área de órdenes ajena");
		String supervisorPropio = altaUsuario("supervisor-area-orden", areaPropia, true);
		asignarRol(supervisorPropio, "SUPERVISION_PRODUCCION");
		asignarRol(supervisorPropio, "RESPONSABLE_MANTENIMIENTO");
		String supervisor = altaUsuario("supervisor-otra-area", otraArea, true);
		asignarRol(supervisor, "SUPERVISION_PRODUCCION");
		asignarRol(supervisor, "RESPONSABLE_MANTENIMIENTO");
		String operadorId = altaUsuario("solo-operacion", areaPropia, true);
		asignarRol(operadorId, "OPERACION");
		RequestPostProcessor operador = user("solo-operacion");
		RequestPostProcessor supervisorLocal = user("supervisor-area-orden");
		RequestPostProcessor supervisorAjeno = user("supervisor-otra-area");
		String lineaPropia = altaComo("lineas", """
				{"nombre":"Línea propia","areaId":"%s"}
				""".formatted(areaPropia), supervisorLocal).path("id").asText();
		String lineaAjena = altaComo("lineas", """
				{"nombre":"Línea ajena","areaId":"%s"}
				""".formatted(otraArea), supervisorAjeno).path("id").asText();
		String propia = guardarOrdenConLinea(lineaPropia, "BORRADOR");
		String ajena = guardarOrdenProgramada(lineaAjena);
		String version = altaVersionParaOrden(true);
		mvc.perform(get("/api/v1/ordenes-produccion").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/ordenes-produccion").with(operador).param("size", "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(propia));
		mvc.perform(get("/api/v1/ordenes-produccion/{id}", ajena).with(operador))
				.andExpect(status().isNotFound());
		enviarAlta("ordenes-produccion", datosAltaOrden(areaPropia, version), operador)
				.andExpect(status().isForbidden());
		enviarAlta("ordenes-produccion", datosAltaOrden(otraArea, version), supervisorLocal)
				.andExpect(status().isForbidden());
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", propia).with(supervisorLocal).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosTrasladoOrden(UUID.randomUUID().toString())))
				.andExpect(status().isNotFound());
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", ajena).with(supervisorLocal).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosTrasladoOrden(lineaPropia)))
				.andExpect(status().isForbidden());
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", propia).with(supervisorLocal).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosTrasladoOrden(lineaAjena)))
				.andExpect(status().isForbidden());
		String cuentaRegional = altaComo("usuarios", """
				{"nombre":"Supervisor regional de órdenes","referenciaAutenticacion":"supervisor-regional-orden",
				 "activo":true,"areasIds":["%s","%s"]}
				""".formatted(areaPropia, otraArea), user("administrador")).path("id").asText();
		asignarRol(cuentaRegional, "SUPERVISION_PRODUCCION");
		asignarRol(cuentaRegional, "RESPONSABLE_MANTENIMIENTO");
		var supervisorRegional = user("supervisor-regional-orden");
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", propia).with(supervisorRegional).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosTrasladoOrden(lineaAjena)))
				.andExpect(status().isForbidden());

		jdbc.update("UPDATE ordenes_produccion SET version_id = ? WHERE id IN (?, ?)",
				UUID.fromString(version), UUID.fromString(propia), UUID.fromString(ajena));
		String operacionProducto = altaOperacionProducto(version, "Operación en ambas áreas", 1);
		String operacionPropia = altaComo("operaciones-orden", """
				{"ordenId":"%s","operacionProductoId":"%s","secuencia":1}
				""".formatted(propia, operacionProducto), supervisorLocal).path("id").asText();
		String operacionAjena = altaComo("operaciones-orden", """
				{"ordenId":"%s","operacionProductoId":"%s","secuencia":1}
				""".formatted(ajena, operacionProducto), supervisorAjeno).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno de prueba de avance","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		mvc.perform(get("/api/v1/operaciones-orden").with(operador).param("ordenId", propia))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(operacionPropia));
		mvc.perform(get("/api/v1/operaciones-orden").with(operador).param("ordenId", ajena))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
		enviarAlta("registros-produccion", """
				{"operacionOrdenId":"%s","claveOperacion":"%s","total":4,"aceptadas":4,"rechazadas":0,"pendientes":0}
				""".formatted(operacionPropia, UUID.randomUUID()), operador).andExpect(status().isBadRequest());
		UUID ordenSinLinea = UUID.randomUUID();
		UUID operacionSinLinea = UUID.randomUUID();
		jdbc.update("INSERT INTO ordenes_produccion (id, area_id) VALUES (?, ?)", ordenSinLinea, UUID.fromString(areaPropia));
		jdbc.update("INSERT INTO operaciones_orden (id, orden_id) VALUES (?, ?)", operacionSinLinea, ordenSinLinea);
		enviarAlta("registros-produccion", """
				{"operacionOrdenId":"%s","turnoId":"%s","claveOperacion":"%s","total":4,"aceptadas":4,"rechazadas":0,"pendientes":0}
				""".formatted(operacionSinLinea, turno, UUID.randomUUID()), operador).andExpect(status().isConflict());
		enviarAlta("registros-produccion", """
				{"operacionOrdenId":"%s","turnoId":"%s","claveOperacion":"%s","total":4,"aceptadas":4,"rechazadas":0,"pendientes":0}
				""".formatted(operacionAjena, turno, UUID.randomUUID()), operador).andExpect(status().isForbidden());
		jdbc.update("UPDATE ordenes_produccion SET estado = 'EN_PRODUCCION' WHERE id = ?", UUID.fromString(propia));
		enviarAlta("registros-produccion", """
				{"operacionOrdenId":"%s","lineaId":"%s","turnoId":"%s","claveOperacion":"%s","total":4,"aceptadas":4,"rechazadas":0,"pendientes":0}
				""".formatted(operacionPropia, lineaAjena, turno, UUID.randomUUID()), operador).andExpect(status().isBadRequest());

		var creado = deserializar(enviarAlta("registros-produccion", """
				{"operacionOrdenId":"%s","turnoId":"%s","total":"4.50","aceptadas":"4","rechazadas":"0","pendientes":"0.50",
				 "responsableId":"%s","registradoEn":"2000-01-01T00:00:00Z","claveOperacion":"%s"}
				""".formatted(operacionPropia, turno, supervisorPropio, UUID.randomUUID()), operador)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.lineaId").value(lineaPropia))
				.andExpect(jsonPath("$.turnoId").value(turno))
				.andExpect(jsonPath("$.responsableId").value(operadorId))
				.andExpect(jsonPath("$.total").value(4.5))
				.andExpect(jsonPath("$.aceptadas").value(4)));
		assertThat(Instant.parse(creado.path("registradoEn").asText())).isAfter(Instant.parse("2000-01-01T00:00:00Z"));
		String avance = creado.path("id").asText();
		assertThat(deserializar(mvc.perform(get("/api/v1/registros-produccion/{id}", avance).with(operador))
				.andExpect(status().isOk()))).isEqualTo(creado);
		mvc.perform(delete("/api/v1/registros-produccion/{id}", avance).with(operador).with(csrf()))
				.andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/registros-produccion/{id}", avance).with(supervisorAjeno))
				.andExpect(status().isNotFound());

		String destinoLocal = altaComo("lineas", """
				{"nombre":"Línea de destino de la orden propia","areaId":"%s","activo":true}
				""".formatted(areaPropia), supervisorLocal).path("id").asText();
		String otraOrdenPropia = guardarOrdenProgramada(destinoLocal);
		mvc.perform(put("/api/v1/operaciones-orden/{id}", operacionPropia).with(supervisorLocal).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"ordenId":"%s","secuencia":1}
								""".formatted(otraOrdenPropia)))
				.andExpect(status().isConflict());
		// Una orden histórica en borrador puede conservar avances creados antes de #142.
		jdbc.update("UPDATE ordenes_produccion SET estado = 'BORRADOR' WHERE id = ?", UUID.fromString(propia));
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", propia).with(supervisorLocal).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosTrasladoOrden(destinoLocal)))
				.andExpect(status().isOk());
		mvc.perform(put("/api/v1/lineas/{id}", lineaPropia).with(supervisorRegional).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"nombre":"Línea propia","areaId":"%s","activo":true}
								""".formatted(otraArea)))
				.andExpect(status().isConflict());
		mvc.perform(get("/api/v1/registros-produccion/{id}", avance).with(operador))
				.andExpect(status().isOk()).andExpect(jsonPath("$.lineaId").value(lineaPropia));

		String parada = UUID.randomUUID().toString();
		jdbc.update("INSERT INTO paradas (id, linea_id, orden_id) VALUES (?, ?, ?)",
				UUID.fromString(parada), UUID.fromString(lineaPropia), UUID.fromString(ajena));
		mvc.perform(get("/api/v1/paradas/{id}", parada).with(supervisorLocal))
				.andExpect(status().isNotFound());
		enviarAlta("paradas", """
				{"lineaId":"%s","ordenId":"%s"}
				""".formatted(lineaPropia, ajena), supervisorLocal).andExpect(status().isForbidden());
	}

	@Test
	void ejecutaLaOrdenConRelevoYProtegeElObjetivoDesdeElInicio() throws Exception {
		String linea = altaLineaPersonal("Línea para relevo de producción");
		String orden = guardarOrdenConLinea(linea, "BORRADOR");
		var turnoA = usuarioDeArea("ejecucion-operario-inicio", areaPruebas, "OPERACION");
		var turnoB = usuarioDeArea("ejecucion-operario-relevo", areaPruebas, "OPERACION");
		var supervisor = usuarioDeArea("ejecucion-supervisor", areaPruebas, "SUPERVISION_PRODUCCION");
		var ajeno = usuarioDeArea("ejecucion-fuera-de-area", altaArea("Área ajena de ejecución"), "OPERACION");
		String inactivo = altaUsuario("ejecucion-operario-inactivo", areaPruebas, false);
		asignarRol(inactivo, "OPERACION");

		moverEjecucion(orden, "iniciar", supervisor).andExpect(status().isForbidden());
		moverEjecucion(orden, "iniciar", user("ejecucion-operario-inactivo"))
				.andExpect(status().isForbidden());
		moverEjecucion(orden, "iniciar", ajeno).andExpect(status().isNotFound());
		moverEjecucion(orden, "iniciar", turnoA).andExpect(status().isConflict());
		editarObjetivo(orden, 90, supervisor).andExpect(status().isOk());
		jdbc.update("UPDATE ordenes_produccion SET estado = 'PROGRAMADA' WHERE id = ?", UUID.fromString(orden));
		editarObjetivo(orden, 100, supervisor).andExpect(status().isOk());
		moverEjecucion(orden, "reanudar", turnoA).andExpect(status().isConflict());
		moverEjecucion(orden, "iniciar", turnoA).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("EN_PRODUCCION"));
		moverEjecucion(orden, "iniciar", turnoA).andExpect(status().isConflict());
		pausarEjecucion(orden, "{\"motivo\":\"  \"}", turnoB)
				.andExpect(status().isBadRequest());
		editarObjetivo(orden, 110, supervisor).andExpect(status().isConflict());
		pausarEjecucion(orden, "{\"motivo\":\" Relevo y ajuste \"}", turnoB)
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PAUSADA"));
		editarObjetivo(orden, 110, supervisor).andExpect(status().isConflict());
		moverEjecucion(orden, "reanudar", turnoB).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("EN_PRODUCCION"))
				.andExpect(jsonPath("$.cantidadObjetivo").value(100));

		UUID inicioPor = usuarios.findTop2ByReferenciaAutenticacion("ejecucion-operario-inicio").getFirst().getId();
		UUID relevoPor = usuarios.findTop2ByReferenciaAutenticacion("ejecucion-operario-relevo").getFirst().getId();
		var eventos = jdbc.queryForList("""
				SELECT tipo, estado_anterior, estado_nuevo, motivo, responsable_id, ocurrido_en
				FROM eventos_orden WHERE orden_id = ? ORDER BY ocurrido_en, id
				""", UUID.fromString(orden));
		assertThat(eventos).extracting(e -> e.get("tipo")).containsExactly("INICIAR", "PAUSAR", "REANUDAR");
		assertThat(eventos).extracting(e -> e.get("responsable_id")).containsExactly(inicioPor, relevoPor, relevoPor);
		assertThat(eventos).extracting(e -> e.get("estado_anterior")).containsExactly("PROGRAMADA", "EN_PRODUCCION", "PAUSADA");
		assertThat(eventos).extracting(e -> e.get("estado_nuevo")).containsExactly("EN_PRODUCCION", "PAUSADA", "EN_PRODUCCION");
		assertThat(eventos).extracting(e -> e.get("motivo")).containsExactly(null, "Relevo y ajuste", null);
		assertThat(eventos).allSatisfy(e -> assertThat(e.get("ocurrido_en")).isNotNull());
	}

	@Test
	void solicitaConfirmacionAlIniciarOtraOrdenEnLaMismaLinea() throws Exception {
		String linea = altaLineaPersonal("Línea compartida durante el inicio de órdenes");
		String primera = guardarOrdenProgramada(linea);
		String segunda = guardarOrdenProgramada(linea);
		CyclicBarrier barrera = new CyclicBarrier(2);
		List<String> ordenes = List.of(primera, segunda);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var solicitudes = ordenes.stream().<Callable<MvcResult>>map(orden -> () -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarEjecucion(orden, "iniciar", 0, "", user("operador")).andReturn();
			}).toList();
			var resultados = ejecutor.invokeAll(solicitudes, 15, TimeUnit.SECONDS);
			var respuestaPrimera = resultados.get(0).get().getResponse();
			var respuestaSegunda = resultados.get(1).get().getResponse();
			assertThat(List.of(respuestaPrimera.getStatus(), respuestaSegunda.getStatus())).containsExactlyInAnyOrder(200, 409);
			boolean primeraInicio = respuestaPrimera.getStatus() == 200;
			var respuestaAviso = primeraInicio ? respuestaSegunda : respuestaPrimera;
			var problema = jsonMapper.readTree(respuestaAviso.getContentAsString(StandardCharsets.UTF_8));
			assertThat(problema.path("codigo").asText()).isEqualTo("LINEA_COMPARTIDA_REQUIERE_CONFIRMACION");
			assertThat(problema.path("lineaId").asText()).isEqualTo(linea);
			assertThat(problema.path("detail").asText()).contains("Confirmá que la máquina que vas a usar esté libre.");
			String esperando = primeraInicio ? segunda : primera;
			String iniciada = primeraInicio ? primera : segunda;
			mvc.perform(get("/api/v1/ordenes-produccion/{id}/ejecucion", esperando).with(user("operador")))
					.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PROGRAMADA"))
					.andExpect(jsonPath("$.revisionEjecucion").value(0));
			confirmarLineaCompartida(esperando, "iniciar", 0, linea, user("operador")).andExpect(status().isOk())
					.andExpect(jsonPath("$.estado").value("EN_PRODUCCION"));
			String historial = "/api/v1/ordenes-produccion/{id}/ejecucion/historial";
			mvc.perform(get(historial, esperando).with(user("operador"))).andExpect(status().isOk())
					.andExpect(jsonPath("$.page.totalElements").value(1))
					.andExpect(jsonPath("$.content[0].detalle.lineaCompartidaConfirmada").value(true))
					.andExpect(jsonPath("$.content[0].detalle.lineaId").value(linea));
			mvc.perform(get(historial, iniciada).with(user("operador"))).andExpect(status().isOk())
					.andExpect(jsonPath("$.content[0].detalle").value(org.hamcrest.Matchers.nullValue()));
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ordenes_produccion WHERE linea_id = ? AND estado = 'EN_PRODUCCION'",
				Long.class, UUID.fromString(linea))).isEqualTo(2L);
	}

	@Test
	void confirmaLineaCompartidaAlReanudarYRespetaLasSuspensiones() throws Exception {
		String linea = altaLineaPersonal("Línea compartida durante una reanudación");
		String enProduccion = guardarOrdenConLinea(linea, "EN_PRODUCCION");
		String esperando = guardarOrdenConLinea(linea, "PAUSADA");
		var operador = user("operador");
		moverEjecucion(esperando, "reanudar", operador).andExpect(status().isConflict())
				.andExpect(jsonPath("$.codigo").value("LINEA_COMPARTIDA_REQUIERE_CONFIRMACION"));

		var seguridad = usuarioDeArea("seguridad-linea-compartida", areaPruebas, "SEGURIDAD_INDUSTRIAL");
		String reporte = altaComo("reportes-seguridad", reporteEn(areaPruebas), seguridad).path("id").asText();
		String ruta = "reportes-seguridad/" + reporte + "/suspensiones";
		String suspension = altaComo(ruta, datosSuspensionEjecucion("lineaId", linea), seguridad).path("id").asText();
		confirmarLineaCompartida(esperando, "reanudar", 0, linea, operador).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("suspensión de seguridad")))
				.andExpect(jsonPath("$.codigo").doesNotExist());
		mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", suspension).with(seguridad).with(csrf()))
				.andExpect(status().isOk());
		confirmarLineaCompartida(esperando, "reanudar", 0, linea, operador).andExpect(status().isOk());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/ejecucion/historial", esperando).with(operador))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].detalle.lineaCompartidaConfirmada").value(true));

		pausarEjecucion(enProduccion, "{\"motivo\":\"Máquina liberada\"}", operador).andExpect(status().isOk());
		pausarEjecucion(esperando, "{\"motivo\":\"Fin del tramo\"}", operador).andExpect(status().isOk());
		moverEjecucion(enProduccion, "reanudar", operador).andExpect(status().isOk());
	}

	@Test
	void exigeOtraConfirmacionSiCambiaLaLineaAvisada() throws Exception {
		String lineaInicial = altaLineaPersonal("Línea del aviso original");
		String lineaNueva = altaLineaPersonal("Línea después del aviso");
		guardarOrdenConLinea(lineaInicial, "EN_PRODUCCION");
		String orden = guardarOrdenProgramada(lineaInicial);
		var operador = user("operador");
		enviarEjecucion(orden, "iniciar", 0, "", operador).andExpect(status().isConflict())
				.andExpect(jsonPath("$.lineaId").value(lineaInicial));
		confirmarLineaCompartida(orden, "iniciar", 0, "true", operador).andExpect(status().isBadRequest());

		jdbc.update("UPDATE ordenes_produccion SET linea_id = ? WHERE id = ?",
				UUID.fromString(lineaNueva), UUID.fromString(orden));
		confirmarLineaCompartida(orden, "iniciar", 0, lineaInicial, operador).andExpect(status().isConflict())
				.andExpect(jsonPath("$.lineaId").value(lineaNueva));
		guardarOrdenConLinea(lineaNueva, "EN_PRODUCCION");
		confirmarLineaCompartida(orden, "iniciar", 0, lineaInicial, operador).andExpect(status().isConflict())
				.andExpect(jsonPath("$.lineaId").value(lineaNueva));
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/ejecucion", orden).with(operador))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PROGRAMADA"))
				.andExpect(jsonPath("$.revisionEjecucion").value(0));
		confirmarLineaCompartida(orden, "iniciar", 0, lineaNueva, operador).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("EN_PRODUCCION"));
	}

	@Test
	void soloPausaConUnMotivoJsonDeTextoVisible() throws Exception {
		String orden = guardarOrdenConLinea(altaLineaPersonal("Línea para motivos de pausa"), "EN_PRODUCCION");
		var operador = user("operador");
		for (String motivo : List.of("123", "true", "null", "[]", "{}", "\"\\u200B\"", "\"\\u00A0\"",
				"\"\\u2800\\u034F\"", "\"   \"")) {
			enviarEjecucion(orden, "pausar", 0, "{\"motivo\":" + motivo + "}", operador)
					.andExpect(status().isBadRequest());
		}
		enviarEjecucion(orden, "pausar", 0, "{}", operador).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/ejecucion", orden).with(operador))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("EN_PRODUCCION"))
				.andExpect(jsonPath("$.revisionEjecucion").value(0));
		enviarEjecucion(orden, "pausar", 0, "{\"motivo\":\" Revisión de máquina \"}", operador)
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PAUSADA"));
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/ejecucion/historial", orden).with(operador))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].motivo").value("Revisión de máquina"));
	}

	private ResultActions confirmarLineaCompartida(String orden, String accion, long revision, String linea,
			RequestPostProcessor actor)
			throws Exception {
		return mvc.perform(post("/api/v1/ordenes-produccion/{id}/" + accion, orden).with(actor).with(csrf())
				.header("X-Revision-Ejecucion", Long.toString(revision)).header("X-Confirmar-Linea-Compartida", linea));
	}

	@Test
	void rechazaReenviosTardiosAunqueLaOrdenVuelvaAlMismoEstado() throws Exception {
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea con reenvíos tardíos de ejecución"));
		var operador = usuarioDeArea("operador-ejecucion-reenvio", areaPruebas, "OPERACION");
		var relevo = usuarioDeArea("operador-ejecucion-relevo-reenvio", areaPruebas, "OPERACION");
		String ejecucion = "/api/v1/ordenes-produccion/{id}/ejecucion";
		String pausa = "{\"motivo\":\"Cambio de turno\"}";

		mvc.perform(get(ejecucion, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PROGRAMADA"))
				.andExpect(jsonPath("$.revisionEjecucion").value(0));
		mvc.perform(post("/api/v1/ordenes-produccion/{id}/iniciar", orden).with(operador).with(csrf()))
				.andExpect(status().isBadRequest());
		enviarEjecucion(orden, "iniciar", -1, "", operador).andExpect(status().isBadRequest());
		enviarEjecucion(orden, "iniciar", 0, "", operador).andExpect(status().isOk())
				.andExpect(header().string("X-Revision-Ejecucion", "1"));
		enviarEjecucion(orden, "pausar", 1, pausa, operador).andExpect(status().isOk())
				.andExpect(header().string("X-Revision-Ejecucion", "2"));
		enviarEjecucion(orden, "reanudar", 2, "", relevo).andExpect(status().isOk())
				.andExpect(header().string("X-Revision-Ejecucion", "3"));

		enviarEjecucion(orden, "pausar", 1, pausa, operador).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}", orden).with(relevo)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("EN_PRODUCCION"));
		mvc.perform(get(ejecucion + "/historial", orden).with(relevo)).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(3));
		enviarEjecucion(orden, "pausar", 3, pausa, operador).andExpect(status().isOk())
				.andExpect(header().string("X-Revision-Ejecucion", "4"));
		enviarEjecucion(orden, "reanudar", 2, "", relevo).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}", orden).with(relevo)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PAUSADA"));
		mvc.perform(get(ejecucion, orden).with(relevo)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PAUSADA"))
				.andExpect(jsonPath("$.revisionEjecucion").value(4));
		enviarEjecucion(orden, "reanudar", 4, "", relevo).andExpect(status().isOk())
				.andExpect(header().string("X-Revision-Ejecucion", "5"));
		mvc.perform(get(ejecucion + "/historial", orden).with(relevo)).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(5));
	}

	@Test
	void consultaFechasRealesYElMotivoDeLaUltimaPausa() throws Exception {
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea para fechas de ejecución"));
		UUID ordenId = UUID.fromString(orden);
		jdbc.update("UPDATE ordenes_produccion SET inicio_programado = '2000-01-01T12:00:00Z' WHERE id = ?", ordenId);
		var operador = usuarioDeArea("operador-fechas-ejecucion", areaPruebas, "OPERACION");
		var relevo = usuarioDeArea("relevo-historial-ejecucion", areaPruebas, "OPERACION");
		var supervisor = usuarioDeArea("supervisor-fechas-ejecucion", areaPruebas, "SUPERVISION_PRODUCCION");
		String ruta = "/api/v1/ordenes-produccion/{id}/ejecucion";
		String historial = ruta + "/historial";
		jdbc.update("INSERT INTO eventos_orden (id, orden_id, tipo, ocurrido_en) VALUES (?, ?, 'PROGRAMACION_CONFIRMADA', now())",
				UUID.randomUUID(), ordenId);
		mvc.perform(get(historial, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.size").value(20)).andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.inicioReal").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.ultimaPausa").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.ultimaReanudacionEn").value(org.hamcrest.Matchers.nullValue()));

		var antesDelInicio = Instant.now().truncatedTo(ChronoUnit.MICROS);
		moverEjecucion(orden, "iniciar", operador).andExpect(status().isOk());
		moverEjecucion(orden, "iniciar", operador).andExpect(status().isConflict());
		var iniciada = deserializar(mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isOk()));
		var inicioReal = Instant.parse(iniciada.path("inicioReal").asText());
		assertThat(inicioReal).isBetween(antesDelInicio, Instant.now());
		var motivoExcesivo = jsonMapper.createObjectNode().put("motivo", "x".repeat(2001));
		pausarEjecucion(orden, motivoExcesivo.toString(), operador)
				.andExpect(status().isBadRequest());
		mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.ultimaPausa").value(org.hamcrest.Matchers.nullValue()));

		pausarEjecucion(orden, "{\"motivo\":\" Cambio de turno \"}", operador)
				.andExpect(status().isOk());
		var primeraPausa = deserializar(mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.ultimaPausa.motivo").value("Cambio de turno"))
				.andExpect(jsonPath("$.ultimaReanudacionEn").value(org.hamcrest.Matchers.nullValue())));
		moverEjecucion(orden, "reanudar", operador).andExpect(status().isOk());
		pausarEjecucion(orden, "{\"motivo\":\" Ajuste de formato \"}", relevo)
				.andExpect(status().isOk());
		moverEjecucion(orden, "reanudar", relevo).andExpect(status().isOk());

		var fechas = deserializar(mvc.perform(get(ruta, orden).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.ultimaPausa.motivo").value("Ajuste de formato")));
		var ultimaPausa = Instant.parse(fechas.path("ultimaPausa").path("ocurridaEn").asText());
		var ultimaReanudacion = Instant.parse(fechas.path("ultimaReanudacionEn").asText());
		assertThat(Instant.parse(fechas.path("inicioReal").asText())).isEqualTo(inicioReal);
		assertThat(ultimaPausa).isAfter(Instant.parse(primeraPausa.path("ultimaPausa").path("ocurridaEn").asText()));
		assertThat(ultimaReanudacion).isAfter(ultimaPausa);

		var pagina = deserializar(mvc.perform(get(historial, orden).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.size").value(20)).andExpect(jsonPath("$.page.totalElements").value(5)));
		var eventos = StreamSupport.stream(pagina.path("content").spliterator(), false).toList();
		assertThat(eventos).extracting(e -> e.path("tipo").asText())
				.containsExactly("REANUDAR", "PAUSAR", "REANUDAR", "PAUSAR", "INICIAR");
		assertThat(eventos.get(0).path("estadoAnterior").asText()).isEqualTo("PAUSADA");
		assertThat(eventos.get(0).path("estadoNuevo").asText()).isEqualTo("EN_PRODUCCION");
		assertThat(eventos).extracting(e -> e.path("responsableNombre").asText()).containsExactly(
				"relevo-historial-ejecucion", "relevo-historial-ejecucion",
				"operador-fechas-ejecucion", "operador-fechas-ejecucion", "operador-fechas-ejecucion");
		assertThat(eventos.get(0).path("ocurridoEn")).isEqualTo(fechas.path("ultimaReanudacionEn"));
		assertThat(eventos.get(1).path("ocurridoEn")).isEqualTo(fechas.path("ultimaPausa").path("ocurridaEn"));
		assertThat(eventos.get(1).path("motivo")).isEqualTo(fechas.path("ultimaPausa").path("motivo"));
		assertThat(eventos.get(4).path("ocurridoEn")).isEqualTo(fechas.path("inicioReal"));
		for (int numero = 0; numero < 3; numero++) {
			var parcial = deserializar(mvc.perform(get(historial, orden).with(operador).param("size", "2")
							.param("page", Integer.toString(numero)).param("sort", "ocurridoEn,asc")).andExpect(status().isOk())
					.andExpect(jsonPath("$.page.number").value(numero)).andExpect(jsonPath("$.page.totalElements").value(5))
					.andExpect(jsonPath("$.page.totalPages").value(3)));
			assertThat(StreamSupport.stream(parcial.path("content").spliterator(), false).toList())
					.containsExactlyElementsOf(eventos.subList(numero * 2, Math.min(numero * 2 + 2, eventos.size())));
		}
		mvc.perform(get(historial, orden).with(supervisor).param("size", "2").param("page", "2147483647"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty())
				.andExpect(jsonPath("$.page.totalElements").value(5));
	}

	@Test
	void historialEjecucionUsaElAreaDeLaOrdenYConservaLosDatosHistoricosDesconocidos() throws Exception {
		String linea = altaLineaPersonal("Línea para historial de ejecución");
		String orden = guardarOrdenProgramada(linea);
		String otraOrden = guardarOrdenProgramada(linea);
		jdbc.update("UPDATE ordenes_produccion SET linea_id = NULL WHERE id = ?", UUID.fromString(orden));
		UUID eventoSinFecha = UUID.randomUUID();
		UUID primeraPausa = UUID.fromString("00000000-0000-4000-8000-000000000145");
		UUID segundaPausa = UUID.fromString("00000000-0000-4000-8000-000000000146");
		String insertar = """
				INSERT INTO eventos_orden (id, orden_id, tipo, motivo, ocurrido_en)
				VALUES (?, ?, ?, ?, ?)
				""";
		var fecha = Timestamp.from(Instant.parse("2026-12-13T12:00:00Z"));
		jdbc.update(insertar, eventoSinFecha, UUID.fromString(orden), "INICIAR", null, null);
		jdbc.update(insertar, primeraPausa, UUID.fromString(orden), "PAUSAR", "Primera pausa", fecha);
		jdbc.update(insertar, segundaPausa, UUID.fromString(orden), "PAUSAR", "Segunda pausa", fecha);

		String ruta = "/api/v1/ordenes-produccion/{id}/ejecucion";
		String historial = ruta + "/historial";
		var supervisor = usuarioDeArea("supervisor-historial-ejecucion", areaPruebas, "SUPERVISION_PRODUCCION");
		var ajeno = usuarioDeArea("ajeno-historial-ejecucion", altaArea("Área ajena de historial"), "OPERACION");
		var inventario = usuarioDeArea("inventario-historial-ejecucion", areaPruebas, "INVENTARIO");
		mvc.perform(get(historial, orden).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
		mvc.perform(get(historial, orden).with(ajeno)).andExpect(status().isNotFound());
		mvc.perform(get(historial, UUID.randomUUID()).with(supervisor)).andExpect(status().isNotFound());
		mvc.perform(get(historial, orden).with(inventario)).andExpect(status().isForbidden());
		mvc.perform(get(historial, otraOrden).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isEmpty()).andExpect(jsonPath("$.page.totalElements").value(0));
		var eventos = deserializar(mvc.perform(get(historial, orden).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(3))
				.andExpect(jsonPath("$.content[0].id").value(segundaPausa.toString()))
				.andExpect(jsonPath("$.content[1].id").value(primeraPausa.toString()))
				.andExpect(jsonPath("$.content[2].id").value(eventoSinFecha.toString()))
				.andExpect(jsonPath("$.content[2].ocurridoEn").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.content[2].responsableId").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.content[2].motivo").value(org.hamcrest.Matchers.nullValue())));
		var fechas = deserializar(mvc.perform(get(ruta, orden).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.inicioReal").value(org.hamcrest.Matchers.nullValue())));
		assertThat(fechas.path("ultimaPausa").path("motivo")).isEqualTo(eventos.path("content").get(0).path("motivo"));
		assertThat(fechas.path("ultimaPausa").path("ocurridaEn")).isEqualTo(eventos.path("content").get(0).path("ocurridoEn"));
	}

	@Test
	void restringeLasFechasDeEjecucionPorAreaYConservaLosDatosHistoricosDesconocidos() throws Exception {
		String orden = guardarOrdenConLinea(altaLineaPersonal("Línea con historial de ejecución incompleto"), "PAUSADA");
		String ruta = "/api/v1/ordenes-produccion/{id}/ejecucion";
		var ajeno = usuarioDeArea("ajeno-fechas-ejecucion", altaArea("Área ajena de fechas de ejecución"), "OPERACION");
		var inventario = usuarioDeArea("inventario-fechas-ejecucion", areaPruebas, "INVENTARIO");
		mvc.perform(get(ruta, orden).with(ajeno)).andExpect(status().isNotFound());
		mvc.perform(get(ruta, UUID.randomUUID()).with(user("operador"))).andExpect(status().isNotFound());
		mvc.perform(get(ruta, orden).with(inventario)).andExpect(status().isForbidden());
		moverEjecucion(orden, "reanudar", user("operador")).andExpect(status().isOk());
		mvc.perform(get(ruta, orden).with(user("operador"))).andExpect(status().isOk())
				.andExpect(jsonPath("$.inicioReal").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.ultimaPausa").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.ultimaReanudacionEn").isNotEmpty());
	}

	@Test
	void ejecucionRespetaSuspensionesPorAreaLineaYOperacion() throws Exception {
		String linea = altaLineaPersonal("Línea para suspensiones de ejecución");
		String otraLinea = altaLineaPersonal("Otra línea para suspensiones de ejecución");
		String orden = guardarOrdenProgramada(linea);
		String otraOrden = guardarOrdenProgramada(linea);
		String operacion = alta("operaciones-orden", "{\"ordenId\":\"%s\",\"secuencia\":1}".formatted(orden)).path("id").asText();
		String otraOperacion = alta("operaciones-orden", "{\"ordenId\":\"%s\",\"secuencia\":1}".formatted(otraOrden)).path("id").asText();
		var operador = user("operador");
		var seguridad = usuarioDeArea("seguridad-ejecucion", areaPruebas, "SEGURIDAD_INDUSTRIAL");
		String reporte = altaComo("reportes-seguridad", reporteEn(areaPruebas), seguridad).path("id").asText();
		String ruta = "reportes-seguridad/" + reporte + "/suspensiones";
		altaComo(ruta, datosSuspensionEjecucion("operacionOrdenId", otraOperacion), seguridad);
		altaComo(ruta, datosSuspensionEjecucion("lineaId", otraLinea), seguridad);
		String area = altaComo(ruta, datosSuspensionEjecucion("areaId", areaPruebas), seguridad).path("id").asText();
		moverEjecucion(orden, "iniciar", operador).andExpect(status().isConflict());
		mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", area).with(seguridad).with(csrf()))
				.andExpect(status().isOk());
		String suspendidaLinea = altaComo(ruta, datosSuspensionEjecucion("lineaId", linea), seguridad).path("id").asText();
		moverEjecucion(orden, "iniciar", operador).andExpect(status().isConflict());
		mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", suspendidaLinea).with(seguridad).with(csrf()))
				.andExpect(status().isOk());
		moverEjecucion(orden, "iniciar", operador).andExpect(status().isOk());

		String actividad = altaComo(ruta, datosSuspensionEjecucion("operacionOrdenId", operacion), seguridad).path("id").asText();
		pausarEjecucion(orden, "{\"motivo\":\"Control de seguridad\"}", operador)
				.andExpect(status().isOk());
		moverEjecucion(orden, "reanudar", operador).andExpect(status().isConflict());
		mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", actividad).with(operador).with(csrf()))
				.andExpect(status().isForbidden());
		mvc.perform(post("/api/v1/" + ruta + "/{id}/reanudar", actividad).with(seguridad).with(csrf()))
				.andExpect(status().isOk());
		moverEjecucion(orden, "reanudar", operador).andExpect(status().isOk());
	}

	@Test
	void ejecucionExigeLineaActivaYSerializaDosReanudaciones() throws Exception {
		String linea = altaLineaPersonal("Línea para reanudación concurrente");
		String orden = guardarOrdenConLinea(linea, "PAUSADA");
		var operador = user("operador");
		jdbc.update("UPDATE ordenes_produccion SET linea_id = NULL WHERE id = ?", UUID.fromString(orden));
		moverEjecucion(orden, "reanudar", operador).andExpect(status().isConflict());
		jdbc.update("UPDATE ordenes_produccion SET linea_id = ? WHERE id = ?", UUID.fromString(linea), UUID.fromString(orden));
		jdbc.update("UPDATE lineas SET activo = false WHERE id = ?", UUID.fromString(linea));
		moverEjecucion(orden, "reanudar", operador).andExpect(status().isConflict());
		jdbc.update("UPDATE lineas SET activo = true WHERE id = ?", UUID.fromString(linea));
		CyclicBarrier barrera = new CyclicBarrier(2);
		java.util.concurrent.Callable<Integer> solicitud = () -> {
			barrera.await(10, TimeUnit.SECONDS);
			return enviarEjecucion(orden, "reanudar", 0, "", user("operador")).andReturn().getResponse().getStatus();
		};
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var respuestas = ejecutor.invokeAll(List.of(solicitud, solicitud), 15, TimeUnit.SECONDS);
			assertThat(List.of(respuestas.get(0).get(), respuestas.get(1).get())).containsExactlyInAnyOrder(200, 409);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM eventos_orden WHERE orden_id = ? AND tipo = 'REANUDAR'",
				Long.class, UUID.fromString(orden))).isEqualTo(1L);
	}

	@Test
	void ejecucionEsperaUnaSuspensionDeSeguridadEnCursoAntesDeIniciar() throws Exception {
		String area = altaArea("Área para suspensión concurrente con el inicio");
		var operador = usuarioDeArea("ejecucion-suspension-concurrente", area, "OPERACION");
		UUID linea = UUID.randomUUID();
		jdbc.update("INSERT INTO lineas (id, area_id, nombre, activo) VALUES (?, ?, ?, true)",
				linea, UUID.fromString(area), "Línea para suspensión concurrente");
		String orden = guardarOrdenProgramada(linea.toString());

		try (var ejecutor = Executors.newSingleThreadExecutor(); var conexion = dataSource.getConnection()) {
			conexion.setAutoCommit(false);
			try {
				int bloqueador;
				try (var sentencia = conexion.prepareStatement(
						"SELECT pg_backend_pid(), pg_advisory_xact_lock(hashtextextended(?, 0))")) {
					sentencia.setString(1, "retorno-suspension:" + area);
					try (var filas = sentencia.executeQuery()) {
						assertThat(filas.next()).isTrue();
						bloqueador = filas.getInt(1);
					}
				}
				var inicio = ejecutor.submit(() -> moverEjecucion(orden, "iniciar", operador).andReturn().getResponse().getStatus());
				esperarBloqueoPostgresql(bloqueador, "pg_advisory_xact_lock");
				try (var alta = conexion.prepareStatement("""
						INSERT INTO suspensiones_actividad (id, area_id, motivo, inicio)
						VALUES (?, ?, 'Suspensión vigente de Seguridad Industrial', now())
						""")) {
					alta.setObject(1, UUID.randomUUID());
					alta.setObject(2, UUID.fromString(area));
					alta.executeUpdate();
				}
				conexion.commit();
				assertThat(inicio.get(10, TimeUnit.SECONDS)).isEqualTo(409);
			} finally {
				conexion.rollback();
			}
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM eventos_orden WHERE orden_id = ?",
				Long.class, UUID.fromString(orden))).isZero();
		mvc.perform(get("/api/v1/ordenes-produccion/{id}", orden).with(operador))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PROGRAMADA"));
	}

	@Test
	void elConsumoQueEsperaUnaPausaValidaElEstadoActualDeLaOrden() throws Exception {
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea para pausa y consumo concurrentes"));
		UUID ordenId = UUID.fromString(orden);
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID(), lote = UUID.randomUUID();
		String version = altaVersionParaOrden(true);
		jdbc.update("UPDATE ordenes_produccion SET version_id = ? WHERE id = ?", UUID.fromString(version), ordenId);
		String operacion = altaOperacionDeOrden(orden, version);
		jdbc.update("INSERT INTO articulos (id, unidad, activo, requiere_lote) VALUES (?, 'ud', true, true)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO lotes (id, articulo_id) VALUES (?, ?)", lote, articulo);
		jdbc.update("""
				INSERT INTO materiales_requeridos (id, operacion_id, articulo_id, cantidad_por_unidad)
				SELECT ?, operacion_producto_id, ?, 1 FROM operaciones_orden WHERE id = ?
				""", UUID.randomUUID(), articulo, UUID.fromString(operacion));
		var inventario = usuarioDeArea("inventario-pausa-consumo", areaPruebas, "INVENTARIO");
		var operador = user("operador");
		moverEjecucion(orden, "iniciar", operador).andExpect(status().isOk());
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", articulo, almacen, lote, 10, UUID.randomUUID()), inventario);
		String salida = agregarCampo(datosMovimiento("SALIDA", articulo, almacen, lote, 4, UUID.randomUUID()),
				"operacionOrdenId", operacion);
		String motivo = "{\"motivo\":\"Pausa durante el consumo\"}";
		UUID operadorId = usuarios.findTop2ByReferenciaAutenticacion("operador").getFirst().getId();

		try (var ejecutor = Executors.newFixedThreadPool(2); var conexion = dataSource.getConnection()) {
			conexion.setAutoCommit(false);
			try {
				int bloqueador;
				try (var candado = conexion.prepareStatement("SELECT pg_backend_pid() FROM usuarios WHERE id = ? FOR UPDATE")) {
					candado.setObject(1, operadorId);
					try (var filas = candado.executeQuery()) {
						assertThat(filas.next()).isTrue();
						bloqueador = filas.getInt(1);
					}
				}
				var pausa = ejecutor.submit(() -> enviarEjecucion(orden, "pausar", 1, motivo, user("operador"))
						.andReturn().getResponse().getStatus());
				int pidPausa = esperarBloqueoPostgresql(bloqueador, "usuarios");
				var consumo = ejecutor.submit(() -> enviarAlta("movimientos-inventario", salida, inventario)
						.andReturn().getResponse().getStatus());
				esperarBloqueoPostgresql(pidPausa, "ordenes_produccion");
				conexion.rollback();
				assertThat(pausa.get(10, TimeUnit.SECONDS)).isEqualTo(200);
				assertThat(consumo.get(10, TimeUnit.SECONDS)).isEqualTo(409);
			} finally {
				conexion.rollback();
			}
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE operacion_orden_id = ?",
				Long.class, UUID.fromString(operacion))).isZero();
		moverEjecucion(orden, "reanudar", operador).andExpect(status().isOk());
		var original = altaComo("movimientos-inventario", salida, inventario);
		pausarEjecucion(orden, motivo, operador).andExpect(status().isOk());
		assertThat(altaComo("movimientos-inventario", salida, inventario)).isEqualTo(original);
	}

	@Test
	void ejecucionProtegeAltasDeAvanceYReportesPeroAdmiteReintentosEnPausa() throws Exception {
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea para avances durante la ejecución"));
		var operador = user("operador");
		String operacion = configurarConsolidacionParaPrueba(orden, operador);
		String turno = alta("turnos", "{\"nombre\":\"Turno ejecución\",\"inicio\":\"06:00\",\"fin\":\"14:00\"}").path("id").asText();
		String avance = datosAvance(operacion, turno);
		String parcial = datosReporteAvance(turno, 0, 4, 4, 0, false).toString();
		enviarAlta("registros-produccion", avance, operador).andExpect(status().isConflict());
		enviarReporteAvance(orden, parcial, operador).andExpect(status().isConflict());
		moverEjecucion(orden, "iniciar", operador).andExpect(status().isOk());
		var guardado = deserializar(enviarAlta("registros-produccion", avance, operador).andExpect(status().isCreated()));
		var reporte = deserializar(enviarReporteAvance(orden, parcial, operador).andExpect(status().isCreated()));
		pausarEjecucion(orden, "{\"motivo\":\"Pausa de turno\"}", operador)
				.andExpect(status().isOk());
		String otroAvance = datosAvance(operacion, turno);
		String otroReporte = datosReporteAvance(turno, 1, 5, 5, 0, false).toString();
		enviarAlta("registros-produccion", otroAvance, operador).andExpect(status().isConflict());
		enviarReporteAvance(orden, otroReporte, operador).andExpect(status().isConflict());
		assertThat(deserializar(enviarAlta("registros-produccion", avance, operador).andExpect(status().isCreated())))
				.isEqualTo(guardado);
		assertThat(deserializar(enviarReporteAvance(orden, parcial, operador).andExpect(status().isCreated())))
				.isEqualTo(reporte);
		moverEjecucion(orden, "reanudar", operador).andExpect(status().isOk());
		enviarAlta("registros-produccion", otroAvance, operador).andExpect(status().isCreated());
		enviarReporteAvance(orden, otroReporte, operador).andExpect(status().isCreated());
	}

	@Test
	void finalizacionExigeSupervisorDelAreaYMotivoDesdePausa() throws Exception {
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea para finalizar una orden pausada"));
		var operador = usuarioDeArea("operario-finalizacion", areaPruebas, "OPERACION");
		var supervisor = usuarioDeArea("supervisor-finalizacion", areaPruebas, "SUPERVISION_PRODUCCION");
		var ajeno = usuarioDeArea("supervisor-finalizacion-ajeno", altaArea("Área ajena de finalización"),
				"SUPERVISION_PRODUCCION");
		moverEjecucion(orden, "finalizar", supervisor).andExpect(status().isConflict());
		moverEjecucion(orden, "iniciar", operador).andExpect(status().isOk());
		long revisionAnterior = revisionEjecucion(orden);
		pausarEjecucion(orden, "{\"motivo\":\"Parada de máquina\"}", operador).andExpect(status().isOk());
		String json = "{\"motivo\":\"  Se decide terminar desde la pausa  \"}";
		moverEjecucion(orden, "finalizar", operador).andExpect(status().isForbidden());
		moverEjecucion(orden, "finalizar", ajeno).andExpect(status().isNotFound());
		enviarEjecucion(orden, "finalizar", revisionAnterior, json, supervisor).andExpect(status().isConflict());
		for (String invalido : List.of("", "{\"motivo\":null}", "{\"motivo\":123}", "{\"motivo\":\"\u200b\"}")) {
			enviarEjecucion(orden, "finalizar", revisionEjecucion(orden), invalido, supervisor)
					.andExpect(status().isBadRequest());
		}
		mvc.perform(post("/api/v1/ordenes-produccion/{id}/finalizar", orden).with(supervisor)
				.header("X-Revision-Ejecucion", revisionEjecucion(orden)).contentType(MediaType.APPLICATION_JSON).content(json))
				.andExpect(status().isForbidden());
		enviarEjecucion(orden, "finalizar", revisionEjecucion(orden), json, supervisor)
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("FINALIZADA"));
		UUID responsable = usuarios.findTop2ByReferenciaAutenticacion("supervisor-finalizacion").getFirst().getId();
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/revision-final", orden).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PENDIENTE_RESULTADO"))
				.andExpect(jsonPath("$.finalizacion.estadoAnterior").value("PAUSADA"))
				.andExpect(jsonPath("$.finalizacion.motivo").value("Se decide terminar desde la pausa"))
				.andExpect(jsonPath("$.finalizacion.responsableId").value(responsable.toString()))
				.andExpect(jsonPath("$.finalizacion.ocurridoEn").isNotEmpty());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/revision-final", orden).with(ajeno))
				.andExpect(status().isNotFound());
	}

	@Test
	void finalizacionConcurrenteRegistraUnSoloEventoDesdeProduccion() throws Exception {
		String orden = guardarOrdenConLinea(altaLineaPersonal("Línea para finalización concurrente"), "EN_PRODUCCION");
		var supervisor = usuarioDeArea("supervisor-finalizacion-concurrente", areaPruebas, "SUPERVISION_PRODUCCION");
		var barrera = new CyclicBarrier(2);
		Callable<Integer> finalizar = () -> {
			barrera.await(10, TimeUnit.SECONDS);
			return enviarEjecucion(orden, "finalizar", 0, "", supervisor).andReturn().getResponse().getStatus();
		};
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var respuestas = ejecutor.invokeAll(List.of(finalizar, finalizar), 15, TimeUnit.SECONDS);
			assertThat(List.of(respuestas.get(0).get(), respuestas.get(1).get())).containsExactlyInAnyOrder(200, 409);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM eventos_orden WHERE orden_id = ? AND tipo = 'FINALIZAR'",
				Long.class, UUID.fromString(orden))).isEqualTo(1L);
	}

	@Test
	void revisionFinalVinculaLaJustificacionALaCorreccionVigente() throws Exception {
		String orden = ordenParaCorreccion();
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo = 100 WHERE id = ?", UUID.fromString(orden));
		String turno = turnoParaCorreccion();
		var actor = user("operador");
		var parcial = datosReporteAvance(turno, 0, 50, 50, 0, false);
		var anterior = deserializar(enviarReporteAvance(orden, parcial.toString(), actor).andExpect(status().isCreated()));
		moverEjecucion(orden, "finalizar", actor).andExpect(status().isOk());
		assertThat(deserializar(enviarReporteAvance(orden, parcial.toString(), actor).andExpect(status().isCreated())))
				.isEqualTo(anterior);
		enviarReporteAvance(orden, datosReporteAvance(turno, 1, 60, 60, 0, false).toString(), actor)
				.andExpect(status().isConflict());
		String motivo = "{\"revisionEsperada\":2,\"motivo\":\"Cinco unidades descartadas\"}";
		justificarResultado(orden, motivo, actor).andExpect(status().isConflict());
		var resultado = deserializar(enviarReporteAvance(orden,
				datosReporteAvance(turno, 1, 100, 95, 5, true).toString(), actor).andExpect(status().isCreated()));
		var revision = deserializar(justificarResultado(orden, motivo, actor).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("JUSTIFICADA"))
				.andExpect(jsonPath("$.estadoOrden").value("FINALIZADA"))
				.andExpect(jsonPath("$.controlCierre.bloqueos").isEmpty())
				.andExpect(jsonPath("$.diferenciaAceptadas").value(-5))
				.andExpect(jsonPath("$.diferenciaAceptadasExacta").value("-5"))
				.andExpect(jsonPath("$.avance.rechazadas").value(5)));
		assertThat(deserializar(justificarResultado(orden, motivo, actor).andExpect(status().isOk()))).isEqualTo(revision);
		justificarResultado(orden, motivo.replace("Cinco unidades descartadas", "Motivo distinto"), actor)
				.andExpect(status().isConflict());

		var datos = datosCorreccion("REPORTE_GLOBAL", resultado.path("id").asText());
		datos.putObject("cantidades").put("procesadas", 100).put("aceptadas", 96)
				.put("rechazadas", 4).put("pendientes", 0);
		var correccion = altaComo("correcciones-produccion", datos.toString(), actor);
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/revision-final", orden).with(actor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("REQUIERE_JUSTIFICACION"))
				.andExpect(jsonPath("$.controlCierre.bloqueos[0]").value("JUSTIFICACION_REQUERIDA"))
				.andExpect(jsonPath("$.diferenciaAceptadas").value(-4))
				.andExpect(jsonPath("$.justificacionVigente").isEmpty());
		justificarResultado(orden, motivo, actor).andExpect(status().isConflict());
		var motivoActual = jsonMapper.createObjectNode().put("revisionEsperada", 2)
				.put("ultimaCorreccionIdEsperada", correccion.path("id").asText()).put("motivo", "Cuatro descartes confirmados");
		justificarResultado(orden, motivoActual.toString(), actor).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("JUSTIFICADA"));
		assertThat(jdbc.queryForList("""
				SELECT motivo FROM eventos_orden WHERE orden_id = ? AND tipo = 'JUSTIFICAR_RESULTADO_FINAL'
				""", String.class, UUID.fromString(orden)))
				.containsExactlyInAnyOrder("Cinco unidades descartadas", "Cuatro descartes confirmados");
	}

	private ResultActions justificarResultado(String orden, String cuerpo, RequestPostProcessor actor) throws Exception {
		return mvc.perform(put("/api/v1/ordenes-produccion/{id}/revision-final/justificacion", orden)
				.with(actor).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(cuerpo));
	}

	@Test
	void cerrarOrdenRevalidaResultadoReservasYJustificacionYConservaLaRevision() throws Exception {
		var actor = user("operador");
		String orden = ordenParaCierre(95);
		String solicitud = "{\"revisionEsperada\":1}";
		transicionTerminal(orden, "cerrar", solicitud, actor).andExpect(status().isConflict());
		var justificacion = deserializar(justificarResultado(orden,
				"{\"revisionEsperada\":1,\"motivo\":\"Cinco descartes\"}", actor).andExpect(status().isOk()));
		String justificacionId = justificacion.path("justificacionVigente").path("id").asText();
		transicionTerminal(orden, "cerrar", solicitud, actor).andExpect(status().isConflict());
		solicitud = "{\"revisionEsperada\":1,\"justificacionIdEsperada\":\"%s\"}".formatted(justificacionId);
		UUID reserva = reservaParaTransicion(orden, null);
		transicionTerminal(orden, "cerrar", solicitud, actor).andExpect(status().isConflict());
		enviarAlta("reservas-materiales/" + reserva + "/liberacion", "{\"motivo\":\"Devolución\"}", actor)
				.andExpect(status().isOk());
		transicionTerminal(orden, "cerrar", solicitud, actor).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("CERRADA"));
		transicionTerminal(orden, "cerrar", solicitud, actor).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/historial", orden).with(actor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].tipo").value("CERRAR"))
				.andExpect(jsonPath("$.content[0].detalle.aceptadas").value("95"))
				.andExpect(jsonPath("$.content[0].detalle.justificacionId").value(justificacionId));
		var operador = usuarioDeArea("operador-lectura-cierre", areaPruebas, "OPERACION");
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/historial", orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].tipo").value("CERRAR"))
				.andExpect(jsonPath("$.content[0].detalle.justificacionId").doesNotExist());
	}

	@Test
	void cancelarOrdenProtegePermisosMotivoYReservasFueraDeAmbito() throws Exception {
		String orden = ordenParaCorreccion();
		String areaAjena = altaArea("Área fuera de alcance al cancelar");
		var actor = user("operador");
		var otro = usuarioDeArea("otro-supervisor-cancelar", areaAjena, "SUPERVISION_PRODUCCION");
		var operador = usuarioDeArea("operador-cancelar", areaPruebas, "OPERACION");
		UUID visible = reservaParaTransicion(orden, null), oculta = reservaParaTransicion(orden, areaAjena);
		String operacion = jdbc.queryForObject("SELECT operacion_consolidacion_id::text FROM ordenes_produccion WHERE id=?::uuid", String.class, orden);
		String turno = turnoParaCorreccion();
		String avance = datosAvance(operacion, turno);
		var avanceOriginal = deserializar(enviarAlta("registros-produccion", avance, actor).andExpect(status().isCreated()));
		String solicitud = solicitudCancelacion("EN_PRODUCCION");
		transicionTerminal(orden, "cancelar", solicitud, operador).andExpect(status().isForbidden());
		transicionTerminal(orden, "cancelar", solicitud, otro).andExpect(status().isNotFound());
		transicionTerminal(orden, "cerrar", "{\"revisionEsperada\":1}", operador).andExpect(status().isForbidden());
		transicionTerminal(orden, "cerrar", "{\"revisionEsperada\":1}", otro).andExpect(status().isNotFound());
		transicionTerminal(orden, "cancelar", solicitud.replace("\"Decisión de Supervisión\"", "123"), actor)
				.andExpect(status().isBadRequest());
		transicionTerminal(orden, "cancelar", solicitud.replace("Decisión de Supervisión", "\u200b\u00a0"), actor)
				.andExpect(status().isBadRequest());
		transicionTerminal(orden, "cancelar", solicitudCancelacion("PAUSADA"), actor).andExpect(status().isConflict());
		transicionTerminal(orden, "cancelar", solicitud, actor).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("CANCELADA"));
		assertThat(deserializar(enviarAlta("registros-produccion", avance, actor).andExpect(status().isCreated())))
				.isEqualTo(avanceOriginal);
		enviarAlta("registros-produccion", datosAvance(operacion, turno), actor).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT estado FROM reservas_materiales WHERE id = ?", String.class, visible)).isEqualTo("ACTIVA");
		UUID evento = jdbc.queryForObject("SELECT id FROM eventos_orden WHERE orden_id=?::uuid AND tipo='CANCELAR'", UUID.class, orden);
		assertThat(jdbc.queryForObject("SELECT detalle::text FROM eventos_orden WHERE id=?", String.class, evento))
				.contains(visible.toString(), oculta.toString());
		enviarAlta("reservas-materiales/" + visible + "/liberacion", "{\"motivo\":\"Devolución posterior\"}", actor)
				.andExpect(status().isOk());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/historial", orden).with(actor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].detalle.reservasPendientesIds", contains(visible.toString())))
				.andExpect(jsonPath("$.content[0].motivo").value("Decisión de Supervisión"));
		mvc.perform(get("/api/v1/eventos-orden/{id}", evento).with(actor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.detalle.reservasPendientesIds", contains(visible.toString())));
		mvc.perform(get("/api/v1/eventos-orden/{id}", evento).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.detalle").isEmpty());
	}

	@Test
	void cierresYCancelacionesConcurrentesRegistranUnSoloEvento() throws Exception {
		var actor = user("operador");
		for (String accion : List.of("cerrar", "cancelar")) {
			boolean cierre = accion.equals("cerrar");
			String orden = cierre ? ordenParaCierre(100) : ordenParaCorreccion();
			String cuerpo = cierre ? "{\"revisionEsperada\":1}" : solicitudCancelacion("EN_PRODUCCION");
			try (var ejecutor = Executors.newFixedThreadPool(2); var conexion = dataSource.getConnection()) {
				int pid = bloquearFilaHu13(conexion, "SELECT pg_backend_pid() FROM ordenes_produccion WHERE id=? FOR UPDATE", UUID.fromString(orden));
				try {
					var primera = ejecutor.submit(() -> transicionTerminal(orden, accion, cuerpo, actor).andReturn().getResponse().getStatus());
					esperarBloqueoPostgresql(pid, "ordenes_produccion");
					var segunda = ejecutor.submit(() -> transicionTerminal(orden, accion, cuerpo, actor).andReturn().getResponse().getStatus());
					conexion.commit();
					assertThat(List.of(primera.get(10, TimeUnit.SECONDS), segunda.get(10, TimeUnit.SECONDS)))
							.containsExactlyInAnyOrder(200, 409);
				} finally {
					conexion.rollback();
				}
			}
			assertThat(jdbc.queryForObject("SELECT count(*) FROM eventos_orden WHERE orden_id=?::uuid AND tipo=?",
					Long.class, orden, cierre ? "CERRAR" : "CANCELAR")).isEqualTo(1L);
		}
	}

	private String ordenParaCierre(int aceptadas) throws Exception {
		String orden = ordenParaCorreccion();
		var actor = user("operador");
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo=100 WHERE id=?::uuid", orden);
		moverEjecucion(orden, "finalizar", actor).andExpect(status().isOk());
		var reporte = datosReporteAvance(turnoParaCorreccion(), 0, 100, aceptadas, 100 - aceptadas, true);
		enviarReporteAvance(orden, reporte.toString(), actor).andExpect(status().isCreated());
		return orden;
	}

	@Test
	void cancelacionConcurrenteConLiberacionCapturaElEstadoConfirmadoDeLaReserva() throws Exception {
		String orden = ordenParaCorreccion();
		UUID reserva = reservaParaTransicion(orden, null);
		var actor = user("operador");
		try (var ejecutor = Executors.newFixedThreadPool(2); var conexion = dataSource.getConnection()) {
			int pid = bloquearFilaHu13(conexion, "SELECT pg_backend_pid() FROM reservas_materiales WHERE id=? FOR UPDATE", reserva);
			try {
				var liberar = ejecutor.submit(() -> enviarAlta("reservas-materiales/" + reserva + "/liberacion",
						"{\"motivo\":\"Liberación concurrente\"}", actor).andReturn().getResponse().getStatus());
				int pidLiberacion = esperarBloqueoPostgresql(pid, "reservas_materiales");
				var cancelar = ejecutor.submit(() -> transicionTerminal(orden, "cancelar", solicitudCancelacion("EN_PRODUCCION"), actor)
						.andReturn().getResponse().getStatus());
				esperarBloqueoPostgresql(pidLiberacion, "ordenes_produccion");
				conexion.commit();
				assertThat(liberar.get(10, TimeUnit.SECONDS)).isEqualTo(200);
				assertThat(cancelar.get(10, TimeUnit.SECONDS)).isEqualTo(200);
			} finally {
				conexion.rollback();
			}
		}
		assertThat(jdbc.queryForObject("SELECT detalle -> 'reservasPendientesIds' FROM eventos_orden WHERE orden_id=?::uuid AND tipo='CANCELAR'",
				String.class, orden)).isEqualTo("[]");
	}

	@Test
	void cancelacionConcurrenteConAltaIncluyeLaReservaYBloqueaAltasPosteriores() throws Exception {
		var caso = prepararCalidadLote("reserva-antes-de-cancelar", false, 10);
		String orden = caso.orden().toString();
		String area = jdbc.queryForObject("SELECT area_id::text FROM ordenes_produccion WHERE id=?", String.class, caso.orden());
		var supervisor = usuarioDeArea("supervisor-cancelacion-reserva", area, "SUPERVISION_PRODUCCION");
		UUID reserva;
		try (var ejecutor = Executors.newFixedThreadPool(2); var conexion = dataSource.getConnection()) {
			int pid = bloquearFilaHu13(conexion, "SELECT pg_backend_pid() FROM articulos WHERE id=? FOR UPDATE", caso.articulo());
			try {
				var alta = ejecutor.submit(() -> altaComo("reservas-materiales", datosReservaCalidad(caso, 2), caso.inventario()));
				int pidAlta = esperarBloqueoPostgresql(pid, "articulos");
				var cancelar = ejecutor.submit(() -> transicionTerminal(orden, "cancelar", solicitudCancelacion("EN_PRODUCCION"), supervisor)
						.andReturn().getResponse().getStatus());
				esperarBloqueoPostgresql(pidAlta, "ordenes_produccion");
				conexion.commit();
				reserva = UUID.fromString(alta.get(10, TimeUnit.SECONDS).path("id").asText());
				assertThat(cancelar.get(10, TimeUnit.SECONDS)).isEqualTo(200);
			} finally {
				conexion.rollback();
			}
		}
		assertThat(jdbc.queryForObject("SELECT detalle -> 'reservasPendientesIds' FROM eventos_orden WHERE orden_id=? AND tipo='CANCELAR'",
				String.class, caso.orden())).contains(reserva.toString());
		enviarAlta("reservas-materiales", datosReservaCalidad(caso, 1), caso.inventario()).andExpect(status().isConflict());
	}

	private UUID reservaParaTransicion(String orden, String areaLote) {
		UUID articulo = UUID.randomUUID(), lote = areaLote == null ? null : UUID.randomUUID();
		UUID reserva = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, nombre, unidad) VALUES (?, 'Material de transición', 'kg')", articulo);
		if (lote != null) {
			jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) VALUES (?, ?, ?::uuid)", lote, articulo, areaLote);
		}
		jdbc.update("INSERT INTO reservas_materiales (id, orden_id, articulo_id, lote_id, cantidad, estado) VALUES (?, ?::uuid, ?, ?, 5, 'ACTIVA')",
				reserva, orden, articulo, lote);
		return reserva;
	}

	private String solicitudCancelacion(String estado) {
		return """
				{"estadoEsperado":"%s","revisionEjecucionEsperada":0,"revisionProgramacionEsperada":0,"motivo":"Decisión de Supervisión"}
				""".formatted(estado);
	}

	private ResultActions transicionTerminal(String orden, String accion, String cuerpo, RequestPostProcessor actor) throws Exception {
		return mvc.perform(post("/api/v1/ordenes-produccion/{id}/" + accion, orden).with(actor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(cuerpo));
	}

	@Test
	void revisionDeCierreReflejaPendientesYLaLiberacionDeReservasDeLaOrden() throws Exception {
		String orden = ordenParaCorreccion();
		String otraOrden = ordenParaCorreccion();
		UUID articulo = UUID.randomUUID(), vigente = UUID.randomUUID(), historica = UUID.randomUUID();
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo = 10 WHERE id = ?::uuid", orden);
		jdbc.update("INSERT INTO articulos (id, nombre, unidad) VALUES (?, 'Material revisión final', 'kg')", articulo);
		jdbc.update("""
				INSERT INTO reservas_materiales (id, orden_id, articulo_id, cantidad, estado) VALUES
				(?, ?::uuid, ?, 5, 'ACTIVA'), (?, ?::uuid, ?, 1, NULL),
				(?, ?::uuid, ?, 3, ' liberada '), (?, ?::uuid, ?, 1, 'CONSUMIDA'),
				(?, ?::uuid, ?, 2, 'CANCELADA'), (?, ?::uuid, ?, 9, 'ACTIVA')
				""", vigente, orden, articulo, historica, orden, articulo,
				UUID.randomUUID(), orden, articulo, UUID.randomUUID(), orden, articulo,
				UUID.randomUUID(), orden, articulo, UUID.randomUUID(), otraOrden, articulo);
		var actor = user("operador");
		String turno = turnoParaCorreccion();
		String ruta = "/api/v1/ordenes-produccion/{id}/revision-final";
		var parcial = datosReporteAvance(turno, 0, 12, 10, 0, false).put("pendientes", 2);
		enviarReporteAvance(orden, parcial.toString(), actor).andExpect(status().isCreated());
		mvc.perform(get(ruta, orden).with(actor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.controlCierre.bloqueos", contains("ESTADO_NO_FINALIZADO",
						"RESULTADO_NO_CONFIRMADO", "UNIDADES_PENDIENTES", "RESERVAS_PENDIENTES")));
		moverEjecucion(orden, "finalizar", actor).andExpect(status().isOk());
		enviarReporteAvance(orden, datosReporteAvance(turno, 1, 12, 10, 2, true).toString(), actor)
				.andExpect(status().isCreated());
		mvc.perform(get(ruta, orden).with(actor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.controlCierre.reservasPendientesVisibles").value(2))
				.andExpect(jsonPath("$.controlCierre.bloqueos", contains("RESERVAS_PENDIENTES")));
		for (var reserva : List.of(vigente, historica)) {
			mvc.perform(post("/api/v1/reservas-materiales/{id}/liberacion", reserva).with(actor).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Devolución al cierre\"}"))
					.andExpect(status().isOk());
		}
		mvc.perform(get(ruta, orden).with(actor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estadoOrden").value("FINALIZADA"))
				.andExpect(jsonPath("$.controlCierre.reservasPendientesVisibles").value(0))
				.andExpect(jsonPath("$.controlCierre.bloqueos").isEmpty());
	}

	@Test
	void revisionDeCierreProtegeLaOrdenYLasReservasFueraDelArea() throws Exception {
		String orden = ordenParaCorreccion();
		String areaAjena = altaArea("Área ajena de revisión final");
		var supervisor = usuarioDeArea("supervisor-revision-final", areaPruebas, "SUPERVISION_PRODUCCION");
		var ajeno = usuarioDeArea("supervisor-ajeno-revision-final", areaAjena, "SUPERVISION_PRODUCCION");
		var operador = usuarioDeArea("operador-revision-final", areaPruebas, "OPERACION");
		UUID articulo = UUID.randomUUID(), lote = UUID.randomUUID(), reserva = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, nombre) VALUES (?, 'Material fuera de alcance')", articulo);
		jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) VALUES (?, ?, ?::uuid)", lote, articulo, areaAjena);
		jdbc.update("""
				INSERT INTO reservas_materiales (id, orden_id, articulo_id, lote_id, cantidad, estado)
				VALUES (?, ?::uuid, ?, ?, 5, 'ACTIVA')
				""", reserva, orden, articulo, lote);
		String ruta = "/api/v1/ordenes-produccion/{id}/revision-final";
		mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isForbidden());
		mvc.perform(get(ruta, orden).with(ajeno)).andExpect(status().isNotFound());
		var respuesta = deserializar(mvc.perform(get(ruta, orden).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.controlCierre.reservasPendientesVisibles").value(0))
				.andExpect(jsonPath("$.controlCierre.bloqueos", contains("ESTADO_NO_FINALIZADO",
						"RESULTADO_NO_CONFIRMADO", "RESERVAS_FUERA_DE_ALCANCE"))));
		assertThat(respuesta.toString()).doesNotContain(reserva.toString(), lote.toString(), articulo.toString());
	}

	@Test
	void recursosOrdenPaginanSoloLosVinculosDirectosYConservanLaLineaRegistrada() throws Exception {
		UUID linea = UUID.fromString(altaLineaPersonal("Línea registrada de recursos"));
		UUID destino = UUID.fromString(altaLineaPersonal("Línea posterior de recursos"));
		UUID orden = UUID.fromString(guardarOrdenConLinea(linea.toString(), "PROGRAMADA"));
		UUID otraOrden = UUID.fromString(guardarOrdenConLinea(linea.toString(), "PROGRAMADA"));
		UUID tarea = UUID.randomUUID(), otraTarea = UUID.randomUUID();
		UUID persona = UUID.fromString(altaPersona("CI-RECURSOS-ORDEN", "Ana Recursos", true));
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID();
		jdbc.update("INSERT INTO operaciones_orden (id, orden_id, secuencia) VALUES (?, ?, 1), (?, ?, 1)",
				tarea, orden, otraTarea, otraOrden);
		jdbc.update("""
				INSERT INTO asignaciones_personal (id, linea_id, persona_id, operacion_orden_id, inicio, fin)
				VALUES (?, ?, ?, ?, '2026-12-14 10:00Z', '2026-12-14 11:00Z'),
				       (?, ?, ?, ?, '2026-12-14 12:00Z', '2026-12-14 13:00Z'),
				       (?, ?, ?, ?, '2026-12-14 14:00Z', '2026-12-14 15:00Z'),
				       (?, ?, ?, NULL, '2026-12-14 16:00Z', '2026-12-14 17:00Z')
				""", UUID.randomUUID(), linea, persona, tarea, UUID.randomUUID(), linea, persona, tarea,
				UUID.randomUUID(), linea, persona, otraTarea, UUID.randomUUID(), linea, persona);
		jdbc.update("INSERT INTO articulos (id, nombre, unidad) VALUES (?, 'Insumo de la orden', 'kg')", articulo);
		jdbc.update("INSERT INTO almacenes (id, nombre) VALUES (?, 'Almacén de la orden')", almacen);
		UUID reservaActiva = UUID.randomUUID(), reservaConsumida = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO reservas_materiales (id, orden_id, articulo_id, almacen_id, cantidad, estado)
				VALUES (?, ?, ?, ?, 2.5, 'ACTIVA'), (?, ?, ?, ?, 1, 'CONSUMIDA'), (?, ?, ?, ?, 99, 'ACTIVA')
				""", reservaActiva, orden, articulo, almacen, reservaConsumida, orden, articulo, almacen,
				UUID.randomUUID(), otraOrden, articulo, almacen);
		jdbc.update("""
				INSERT INTO paradas (id, orden_id, linea_id, inicio, fin, descripcion) VALUES
				(?, ?, ?, '2026-12-14 10:00Z', '2026-12-14 10:08Z', 'Parada cerrada'),
				(?, ?, ?, '2026-12-14 11:00Z', NULL, 'Parada en curso'),
				(?, ?, ?, '2026-12-14 12:00Z', NULL, 'Parada de otra orden'),
				(?, NULL, ?, '2026-12-14 13:00Z', NULL, 'Parada de línea no vinculada')
				""", UUID.randomUUID(), orden, linea, UUID.randomUUID(), orden, linea, UUID.randomUUID(), otraOrden,
				linea, UUID.randomUUID(), linea);
		jdbc.update("UPDATE ordenes_produccion SET linea_id = ? WHERE id = ?", destino, orden);
		var supervisor = usuarioDeArea("supervisor-recursos-orden", areaPruebas, "SUPERVISION_PRODUCCION");
		String ruta = "/api/v1/ordenes-produccion/{id}/";
		for (String recurso : List.of("asignaciones", "reservas", "paradas")) {
			mvc.perform(get(ruta + recurso, orden).with(supervisor).param("page", "1").param("size", "1"))
					.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
					.andExpect(jsonPath("$.page.totalPages").value(2)).andExpect(jsonPath("$.content.length()").value(1));
		}
		mvc.perform(get(ruta + "asignaciones", orden).with(supervisor).param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].persona").value("Ana Recursos"))
				.andExpect(jsonPath("$.content[0].linea").value("Línea registrada de recursos"))
				.andExpect(jsonPath("$.content[0].inicio").value("2026-12-14T12:00:00Z"));
		mvc.perform(get(ruta + "reservas", orden).with(supervisor).param("size", "1").param("sort", "campoInterno"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(reservaActiva.toString()))
				.andExpect(jsonPath("$.content[0].cantidad").value(2.5)).andExpect(jsonPath("$.content[0].unidad").value("kg"));
		mvc.perform(get(ruta + "reservas", orden).with(supervisor).param("page", "1").param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(reservaConsumida.toString()));
		mvc.perform(get(ruta + "reservas", orden).with(supervisor).param("page", "2147483647").param("size", "1000"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.size").value(100))
				.andExpect(jsonPath("$.page.totalElements").value(2)).andExpect(jsonPath("$.content").isEmpty());
		mvc.perform(get(ruta + "paradas", orden).with(supervisor).param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].descripcion").value("Parada en curso"))
				.andExpect(jsonPath("$.content[0].activa").value(true));
		mvc.perform(get(ruta + "paradas", orden).with(supervisor).param("page", "1").param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].duracionSegundos").value(480))
				.andExpect(jsonPath("$.content[0].linea").value("Línea registrada de recursos"));
	}

	@Test
	void recursosOrdenYReservasGeneralesMantienenSusLimitesPorAreaYRol() throws Exception {
		String orden = guardarOrdenConLinea(altaLineaPersonal("Línea de permiso de recursos"), "PROGRAMADA");
		String areaAjena = altaArea("Área ajena de recursos");
		var supervisor = usuarioDeArea("supervisor-permiso-recursos", areaPruebas, "SUPERVISION_PRODUCCION");
		var ajeno = usuarioDeArea("supervisor-ajeno-recursos", areaAjena, "SUPERVISION_PRODUCCION");
		var operador = usuarioDeArea("operacion-permiso-recursos", areaPruebas, "OPERACION");
		UUID reservaAjena = UUID.randomUUID(), reservaVisible = UUID.randomUUID();
		UUID loteAjeno = UUID.randomUUID(), articulo = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, nombre) VALUES (?, 'Material de otro ámbito')", articulo);
		jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) VALUES (?, ?, ?::uuid)", loteAjeno, articulo, areaAjena);
		jdbc.update("INSERT INTO reservas_materiales (id, orden_id, articulo_id, lote_id, cantidad, estado) VALUES (?, ?::uuid, ?, ?, 5, 'ACTIVA')",
				reservaAjena, orden, articulo, loteAjeno);
		String ruta = "/api/v1/ordenes-produccion/{id}/";
		for (String recurso : List.of("asignaciones", "reservas", "paradas")) {
			mvc.perform(get(ruta + recurso, orden).with(ajeno)).andExpect(status().isNotFound());
			mvc.perform(get(ruta + recurso, UUID.randomUUID()).with(supervisor)).andExpect(status().isNotFound());
			mvc.perform(get(ruta + recurso, orden).with(supervisor)).andExpect(status().isOk())
					.andExpect(jsonPath("$.page.totalElements").value(0));
		}
		mvc.perform(get(ruta + "asignaciones", orden).with(operador)).andExpect(status().isForbidden());
		mvc.perform(get(ruta + "reservas", orden).with(operador)).andExpect(status().isForbidden());
		mvc.perform(get(ruta + "paradas", orden).with(operador)).andExpect(status().isOk());
		jdbc.update("INSERT INTO reservas_materiales (id, orden_id, articulo_id, cantidad, estado) VALUES (?, ?::uuid, ?, 2, 'ACTIVA')",
				reservaVisible, orden, articulo);
		mvc.perform(get(ruta + "reservas", orden).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(reservaVisible.toString()));
		mvc.perform(get("/api/v1/reservas-materiales").with(supervisor).param("ordenId", orden))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(reservaVisible.toString()));
		mvc.perform(get("/api/v1/reservas-materiales").with(ajeno).param("ordenId", orden))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get("/api/v1/reservas-materiales").with(operador).param("ordenId", orden))
				.andExpect(status().isForbidden());
		mvc.perform(get("/api/v1/reservas-materiales/{id}", reservaVisible).with(supervisor)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/reservas-materiales/{id}", reservaVisible).with(ajeno)).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/reservas-materiales/{id}", reservaAjena).with(supervisor)).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/reservas-materiales/{id}", reservaVisible).with(operador)).andExpect(status().isForbidden());
		mvc.perform(delete("/api/v1/reservas-materiales/{id}", reservaAjena).with(supervisor).with(csrf()))
				.andExpect(status().isMethodNotAllowed());
	}

	@Test
	void detalleSoloConsultaYConservaLaDiferenciaEntreCantidadesAusentesYCero() throws Exception {
		String orden = ordenParaCorreccion();
		UUID id = UUID.fromString(orden);
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo = 100 WHERE id = ?", id);
		var operario = usuarioDeArea("operario-detalle-cantidades", areaPruebas, "OPERACION");
		var supervisor = usuarioDeArea("supervisor-detalle-cantidades", areaPruebas, "SUPERVISION_PRODUCCION");
		var ajeno = usuarioDeArea("externo-detalle-cantidades", altaArea("Área externa de detalle"), "SUPERVISION_PRODUCCION");
		var personal = usuarioDeArea("personal-detalle-cantidades", areaPruebas, "PERSONAL");
		String ruta = "/api/v1/ordenes-produccion/{id}";

		mvc.perform(get(ruta + "/avance", orden).with(operario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("SIN_REPORTES"))
				.andExpect(jsonPath("$.cantidadObjetivo").value(100))
				.andExpect(jsonPath("$.procesadas").value(nullValue()))
				.andExpect(jsonPath("$.aceptadas").value(nullValue()))
				.andExpect(jsonPath("$.rechazadas").value(nullValue()))
				.andExpect(jsonPath("$.pendientes").value(nullValue()))
				.andExpect(jsonPath("$.aceptadasFaltantes").value(nullValue()));
		enviarReporteAvance(orden, datosReporteAvance(turnoParaCorreccion(), 0, 100, 100, 0, false).toString(),
				user("operador")).andExpect(status().isCreated());

		String instantanea = "SELECT to_jsonb(o)::text FROM ordenes_produccion o WHERE id = ?";
		String antes = jdbc.queryForObject(instantanea, String.class, id);
		for (String seccion : List.of("", "/avance", "/asignaciones", "/reservas", "/paradas", "/historial")) {
			mvc.perform(get(ruta + seccion, orden).with(supervisor)).andExpect(status().isOk());
			mvc.perform(get(ruta + seccion, orden).with(ajeno)).andExpect(status().isNotFound());
			mvc.perform(get(ruta + seccion, orden).with(personal)).andExpect(status().isForbidden());
		}
		mvc.perform(get(ruta + "/avance", orden)).andExpect(status().isUnauthorized());
		mvc.perform(get(ruta + "/avance", orden).with(operario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PARCIAL"))
				.andExpect(jsonPath("$.rechazadas").value(0)).andExpect(jsonPath("$.pendientes").value(0))
				.andExpect(jsonPath("$.aceptadasFaltantes").value(0));
		mvc.perform(get(ruta + "/reservas", orden).with(operario)).andExpect(status().isForbidden());
		mvc.perform(get(ruta + "/asignaciones", orden).with(operario)).andExpect(status().isForbidden());
		mvc.perform(get(ruta + "/paradas", orden).with(operario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get(ruta + "/historial", orden).with(operario)).andExpect(status().isOk());
		assertThat(jdbc.queryForObject(instantanea, String.class, id)).isEqualTo(antes);
	}

	@Test
	void eventosDeOrdenProtegenLasJustificacionesEnListadoDetalleEHistorial() throws Exception {
		String orden = ordenParaCorreccion();
		UUID ordenId = UUID.fromString(orden);
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo = 100 WHERE id = ?", ordenId);
		var actor = user("operador");
		moverEjecucion(orden, "finalizar", actor).andExpect(status().isOk());
		enviarReporteAvance(orden, datosReporteAvance(turnoParaCorreccion(), 0, 100, 95, 5, true).toString(), actor)
				.andExpect(status().isCreated());
		var operario = usuarioDeArea("operario-eventos-justificacion", areaPruebas, "OPERACION");
		var supervisor = usuarioDeArea("supervisor-eventos-justificacion", areaPruebas, "SUPERVISION_PRODUCCION");
		var externo = usuarioDeArea("supervisor-externo-eventos-justificacion", altaArea("Área externa de eventos"),
				"SUPERVISION_PRODUCCION");
		String eventos = "/api/v1/eventos-orden";
		var listadoInicial = deserializar(mvc.perform(get(eventos).with(operario).param("size", "1"))
				.andExpect(status().isOk()));
		int totalOperario = listadoInicial.path("page").path("totalElements").asInt();
		String motivo = "Justificación reservada para el cierre";
		justificarResultado(orden, "{\"revisionEsperada\":1,\"motivo\":\"%s\"}".formatted(motivo), supervisor)
				.andExpect(status().isOk());
		UUID justificacion = jdbc.queryForObject(
				"SELECT id FROM eventos_orden WHERE orden_id = ? AND tipo = 'JUSTIFICAR_RESULTADO_FINAL'", UUID.class, ordenId);
		UUID finalizacion = jdbc.queryForObject(
				"SELECT id FROM eventos_orden WHERE orden_id = ? AND tipo = 'FINALIZAR'", UUID.class, ordenId);

		mvc.perform(get(eventos).with(operario).param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(totalOperario));
		mvc.perform(get(eventos).with(operario).param("size", "2000"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[*].id", org.hamcrest.Matchers.hasItem(finalizacion.toString())))
				.andExpect(jsonPath("$.content[*].tipo", org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("JUSTIFICAR_RESULTADO_FINAL"))));
		mvc.perform(get(eventos).with(supervisor).param("size", "2000"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[*].id", org.hamcrest.Matchers.hasItem(justificacion.toString())));
		mvc.perform(get(eventos).with(externo))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get(eventos + "/{id}", finalizacion).with(operario)).andExpect(status().isOk());
		mvc.perform(get(eventos + "/{id}", justificacion).with(operario)).andExpect(status().isNotFound());
		mvc.perform(get(eventos + "/{id}", justificacion).with(externo)).andExpect(status().isNotFound());
		mvc.perform(get(eventos + "/{id}", justificacion).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.motivo").value(motivo));
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/historial", orden).with(operario))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[*].tipo", org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("JUSTIFICAR_RESULTADO_FINAL"))));

		// El área de una orden histórica sigue identificando su ámbito aunque no tenga línea asociada.
		jdbc.update("UPDATE ordenes_produccion SET linea_id = NULL WHERE id = ?", ordenId);
		mvc.perform(get(eventos + "/{id}", justificacion).with(supervisor)).andExpect(status().isOk());
		mvc.perform(get(eventos + "/{id}", justificacion).with(externo)).andExpect(status().isNotFound());
	}

	@Test
	void historialCompletoOrdenaYPaginaLasFuentesConEmpatesYFechasAusentes() throws Exception {
		String orden = ordenParaCorreccion();
		UUID ordenId = UUID.fromString(orden);
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo = 100, creado_en = '2026-12-14 09:40Z' WHERE id = ?", ordenId);
		String turno = turnoParaCorreccion();
		var actor = user("operador");
		var parcial = deserializar(enviarReporteAvance(orden,
				datosReporteAvance(turno, 0, 50, 50, 0, false).toString(), actor).andExpect(status().isCreated()));
		UUID parcialId = UUID.fromString(parcial.path("id").asText());
		moverEjecucion(orden, "finalizar", actor).andExpect(status().isOk());
		var finalizado = deserializar(enviarReporteAvance(orden,
				datosReporteAvance(turno, 1, 100, 95, 5, true).toString(), actor).andExpect(status().isCreated()));
		String motivo = "Diferencia reservada a Supervisión";
		justificarResultado(orden, "{\"revisionEsperada\":2,\"motivo\":\"%s\"}".formatted(motivo), actor)
				.andExpect(status().isOk());
		var correccion = datosCorreccion("REPORTE_GLOBAL", finalizado.path("id").asText());
		correccion.putObject("cantidades").put("procesadas", 100).put("aceptadas", 96)
				.put("rechazadas", 4).put("pendientes", 0);
		altaComo("correcciones-produccion", correccion.toString(), actor);
		jdbc.update("""
				UPDATE eventos_orden SET ocurrido_en = CASE tipo WHEN 'FINALIZAR' THEN '2026-12-14 10:20Z'::timestamptz
				    ELSE '2026-12-14 10:22Z'::timestamptz END
				WHERE orden_id = ? AND tipo IN ('FINALIZAR', 'JUSTIFICAR_RESULTADO_FINAL')
				""", ordenId);
		jdbc.update("""
				UPDATE reportes_avance_orden SET registrado_en = CASE WHEN resultado_final THEN '2026-12-14 10:21Z'::timestamptz
				    ELSE '2026-12-14 10:15Z'::timestamptz END WHERE orden_id = ?
				""", ordenId);
		jdbc.update("UPDATE correcciones_produccion SET corregido_en = '2026-12-14 10:23Z' WHERE reporte_id = ?",
				UUID.fromString(finalizado.path("id").asText()));

		UUID responsable = usuarios.findTop2ByReferenciaAutenticacion("operador").getFirst().getId();
		UUID linea = jdbc.queryForObject("SELECT linea_id FROM ordenes_produccion WHERE id = ?", UUID.class, ordenId);
		UUID ajena = UUID.randomUUID();
		String otraArea = altaArea("Área ajena del historial completo");
		jdbc.update("INSERT INTO lineas (id, area_id, nombre, activo) VALUES (?, ?::uuid, 'Línea privada', true)", ajena, otraArea);
		String programacion = """
				{"anterior":{"lineaId":"%s"},"nuevo":{"lineaId":"%s","turnoId":"%s"},"interno":"No exponer"}
				""".formatted(ajena, linea, turno);
		jdbc.update("""
				INSERT INTO eventos_orden (id, orden_id, tipo, ocurrido_en, responsable_id, motivo, detalle) VALUES
				(?, ?, 'INICIAR', '2026-12-14 10:01Z', ?, NULL, NULL),
				(?, ?, 'PAUSAR', '2026-12-14 10:15Z', ?, 'Parada breve', NULL),
				('ffffffff-ffff-ffff-ffff-ffffffffffff', ?, 'REANUDAR', '2026-12-14 10:15Z', ?, NULL, NULL),
				(?, ?, 'ORDEN_REPROGRAMADA', NULL, NULL, NULL, NULL),
				(?, ?, 'PROGRAMACION_CONFIRMADA', '2026-12-14 10:00Z', ?, NULL, ?::jsonb)
				""", UUID.randomUUID(), ordenId, responsable, parcialId, ordenId, responsable, ordenId, responsable,
				UUID.randomUUID(), ordenId, UUID.randomUUID(), ordenId, responsable, programacion);

		String ruta = "/api/v1/ordenes-produccion/{id}/historial";
		mvc.perform(get(ruta, orden).with(actor).param("size", "3").param("sort", "ocurridoEn,asc"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(11))
				.andExpect(jsonPath("$.content[*].tipo", contains("CORREGIR_RESULTADO", "JUSTIFICAR_RESULTADO_FINAL", "RESULTADO_FINAL")))
				.andExpect(jsonPath("$.content[0].detalle.anterior.aceptadas").value(95))
				.andExpect(jsonPath("$.content[0].detalle.nuevo.aceptadas").value(96))
				.andExpect(jsonPath("$.content[1].motivo").value(motivo));
		mvc.perform(get(ruta, orden).with(actor).param("size", "3").param("page", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[*].tipo", contains("FINALIZAR", "REANUDAR", "PAUSAR")))
				.andExpect(jsonPath("$.content[2].responsableNombre").isNotEmpty())
				.andExpect(jsonPath("$.content[2].id").value(parcialId.toString()));
		mvc.perform(get(ruta, orden).with(actor).param("size", "3").param("page", "2"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[*].tipo", contains("REPORTE_PARCIAL", "INICIAR", "PROGRAMACION_CONFIRMADA")))
				.andExpect(jsonPath("$.content[0].id").value(parcialId.toString()))
				.andExpect(jsonPath("$.content[2].detalle.nuevo.linea").isNotEmpty())
				.andExpect(jsonPath("$.content[2].detalle.anterior.linea").isEmpty())
				.andExpect(jsonPath("$.content[2].detalle.interno").doesNotExist());
		mvc.perform(get(ruta, orden).with(actor).param("size", "3").param("page", "3"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[*].tipo", contains("CREAR", "ORDEN_REPROGRAMADA")))
				.andExpect(jsonPath("$.content[1].ocurridoEn").isEmpty());

		var operador = usuarioDeArea("solo-operacion-historial-orden", areaPruebas, "OPERACION");
		mvc.perform(get(ruta, orden).with(operador).param("size", "1000"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.size").value(100))
				.andExpect(jsonPath("$.page.totalElements").value(9)).andExpect(jsonPath("$.content.length()").value(9))
				.andExpect(jsonPath("$.content[0].tipo").value("RESULTADO_FINAL"));
		mvc.perform(get(ruta, orden).with(operador).param("page", "2147483647"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(9)).andExpect(jsonPath("$.content").isEmpty());
		var externo = usuarioDeArea("supervisor-ajeno-historial-orden", otraArea, "SUPERVISION_PRODUCCION");
		var inventario = usuarioDeArea("inventario-historial-orden", areaPruebas, "INVENTARIO");
		mvc.perform(get(ruta, orden).with(externo)).andExpect(status().isNotFound());
		mvc.perform(get(ruta, orden).with(inventario)).andExpect(status().isForbidden());
		mvc.perform(get(ruta, UUID.randomUUID()).with(operador)).andExpect(status().isNotFound());
		String vacia = guardarOrdenConLinea(linea.toString(), "BORRADOR");
		jdbc.update("UPDATE ordenes_produccion SET creado_en = NULL, creado_por = NULL WHERE id = ?::uuid", vacia);
		mvc.perform(get(ruta, vacia).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(0)).andExpect(jsonPath("$.content").isEmpty());
	}

	private ResultActions moverEjecucion(String orden, String accion, RequestPostProcessor actor) throws Exception {
		return enviarEjecucion(orden, accion, revisionEjecucion(orden), "", actor);
	}

	private ResultActions pausarEjecucion(String orden, String datos, RequestPostProcessor actor) throws Exception {
		return enviarEjecucion(orden, "pausar", revisionEjecucion(orden), datos, actor);
	}

	private long revisionEjecucion(String orden) {
		return jdbc.queryForObject("""
				SELECT count(*) FROM eventos_orden WHERE orden_id = ? AND tipo IN ('INICIAR', 'PAUSAR', 'REANUDAR')
				""", Long.class, UUID.fromString(orden));
	}

	private ResultActions enviarEjecucion(String orden, String accion, long revision, String datos,
	                                     RequestPostProcessor actor) throws Exception {
		return mvc.perform(post("/api/v1/ordenes-produccion/{id}/" + accion, orden).with(actor).with(csrf())
				.header("X-Revision-Ejecucion", Long.toString(revision)).contentType(MediaType.APPLICATION_JSON).content(datos));
	}

	private ResultActions editarObjetivo(String orden, int objetivo, RequestPostProcessor supervisor) throws Exception {
		return mvc.perform(put("/api/v1/ordenes-produccion/{id}", orden).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"cantidadObjetivo\":%d}".formatted(objetivo)));
	}

	private static String datosSuspensionEjecucion(String campo, String id) {
		return "{\"%s\":\"%s\",\"motivo\":\"Aislar el alcance afectado\"}".formatted(campo, id);
	}

	@Test
	void validaCantidadesExactasDelAvanceYConservaElHistorico() throws Exception {
		String linea = altaLineaPersonal("Línea para validar cantidades");
		String orden = guardarOrdenConLinea(linea, "EN_PRODUCCION");
		String version = altaVersionParaOrden(true);
		jdbc.update("UPDATE ordenes_produccion SET version_id = ? WHERE id = ?",
				UUID.fromString(version), UUID.fromString(orden));
		String operacion = altaOperacionDeOrden(orden, version);
		String turno = alta("turnos", """
				{"nombre":"Turno para validar cantidades","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		var operador = user("operador");
		var valido = jsonMapper.createObjectNode()
				.put("operacionOrdenId", operacion).put("turnoId", turno)
				.put("claveOperacion", UUID.randomUUID().toString())
				.put("total", "0.300").put("aceptadas", "0.10")
				.put("rechazadas", "0.20").put("pendientes", "0");

		for (String campo : List.of("total", "aceptadas", "rechazadas", "pendientes")) {
			var omitido = valido.deepCopy();
			omitido.remove(campo);
			for (var incompleto : List.of(omitido, valido.deepCopy().putNull(campo))) {
				enviarAlta("registros-produccion", incompleto.toString(), operador)
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.detail").value("La cantidad '" + campo + "' es obligatoria."));
			}
			enviarAlta("registros-produccion", valido.deepCopy().put(campo, "-1").toString(), operador)
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.detail").value("La cantidad '" + campo + "' no puede ser negativa."));
		}
		enviarAlta("registros-produccion", valido.deepCopy().put("total", "0.31").toString(), operador)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value(
						"El total procesado debe ser igual a la suma de aceptadas, rechazadas y pendientes."));
		enviarAlta("registros-produccion", valido.deepCopy().put("pendientes", "1E-16384").toString(), operador)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("La cantidad 'pendientes' excede el rango decimal admitido."));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM registros_produccion WHERE operacion_orden_id = ?",
				Long.class, UUID.fromString(operacion))).isZero();

		enviarAlta("registros-produccion", valido.toString(), operador).andExpect(status().isCreated())
				.andExpect(jsonPath("$.total").value(0.3))
				.andExpect(jsonPath("$.pendientes").value(0));
		var ceros = valido.deepCopy().put("total", 0).put("aceptadas", 0).put("rechazadas", 0)
				.put("claveOperacion", UUID.randomUUID().toString());
		enviarAlta("registros-produccion", ceros.toString(), operador).andExpect(status().isCreated());

		UUID historico = UUID.randomUUID();
		jdbc.update("INSERT INTO registros_produccion (id, linea_id, total) VALUES (?, ?, 4)",
				historico, UUID.fromString(linea));
		mvc.perform(get("/api/v1/registros-produccion/{id}", historico).with(operador))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(4))
				.andExpect(jsonPath("$.aceptadas").isEmpty());
	}

	@Test
	void unReintentoConcurrenteDevuelveElMismoAvance() throws Exception {
		String linea = altaLineaPersonal("Línea para probar reintentos");
		String orden = guardarOrdenConLinea(linea, "EN_PRODUCCION");
		String version = altaVersionParaOrden(true);
		jdbc.update("UPDATE ordenes_produccion SET version_id = ? WHERE id = ?",
				UUID.fromString(version), UUID.fromString(orden));
		String operacion = altaOperacionDeOrden(orden, version);
		String turno = alta("turnos", """
				{"nombre":"Turno para probar reintentos","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		var avance = jsonMapper.createObjectNode().put("operacionOrdenId", operacion).put("turnoId", turno)
				.put("total", 4).put("aceptadas", 4).put("rechazadas", 0).put("pendientes", 0);
		enviarAlta("registros-produccion", avance.toString(), user("operador")).andExpect(status().isBadRequest());
		avance.put("claveOperacion", UUID.randomUUID().toString());
		String datos = avance.toString();
		CyclicBarrier barrera = new CyclicBarrier(2);
		java.util.concurrent.Callable<JsonNode> solicitud = () -> {
			barrera.await(10, TimeUnit.SECONDS);
			return deserializar(enviarAlta("registros-produccion", datos, user("operador"))
					.andExpect(status().isCreated()));
		};
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var resultados = ejecutor.invokeAll(List.of(solicitud, solicitud), 15, TimeUnit.SECONDS);
			assertThat(resultados.get(0).get()).isEqualTo(resultados.get(1).get());
		}
		var otroOperador = usuarioDeArea("otro-operador-reintento", areaPruebas, "OPERACION");
		enviarAlta("registros-produccion", datos, otroOperador).andExpect(status().isConflict());
		var datosDistintos = avance.deepCopy().put("total", 5).put("aceptadas", 5);
		enviarAlta("registros-produccion", datosDistintos.toString(), user("operador"))
				.andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM registros_produccion WHERE operacion_orden_id = ?",
				Long.class, UUID.fromString(operacion))).isEqualTo(1L);
	}

	@Test
	void protegeLaVersionConAvancesYRechazaNuevasAltasAlTerminar() throws Exception {
		String linea = altaLineaPersonal("Línea para proteger avances");
		String orden = guardarOrdenConLinea(linea, "BORRADOR");
		String version = altaVersionParaOrden(true);
		String otraVersion = altaVersionParaOrden(true);
		var supervisor = usuarioDeArea("supervisor-proteccion-avance", areaPruebas, "SUPERVISION_PRODUCCION");
		String ruta = "/api/v1/ordenes-produccion/{id}";
		mvc.perform(put(ruta, orden).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"versionId\":\"%s\"}".formatted(version)))
				.andExpect(status().isOk());
		String operacion = altaOperacionDeOrden(orden, version);
		String turno = alta("turnos", """
				{"nombre":"Turno para proteger avances","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		var avance = jsonMapper.createObjectNode().put("operacionOrdenId", operacion).put("turnoId", turno)
				.put("claveOperacion", UUID.randomUUID().toString())
				.put("total", 4).put("aceptadas", 4).put("rechazadas", 0).put("pendientes", 0);
		var operador = user("operador");
		jdbc.update("UPDATE ordenes_produccion SET estado = 'EN_PRODUCCION' WHERE id = ?", UUID.fromString(orden));
		var creado = deserializar(enviarAlta("registros-produccion", avance.toString(), operador)
				.andExpect(status().isCreated()));
		jdbc.update("UPDATE ordenes_produccion SET estado = 'BORRADOR' WHERE id = ?", UUID.fromString(orden));
		mvc.perform(put(ruta, orden).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"versionId\":\"%s\"}".formatted(otraVersion)))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(containsString("con avances registrados")));
		mvc.perform(get(ruta, orden).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.versionId").value(version));

		for (String estado : List.of("FINALIZADA", "CERRADA", "CANCELADA")) {
			jdbc.update("UPDATE ordenes_produccion SET estado = ? WHERE id = ?", estado, UUID.fromString(orden));
			var nuevo = avance.deepCopy().put("claveOperacion", UUID.randomUUID().toString());
			enviarAlta("registros-produccion", nuevo.toString(), operador).andExpect(status().isConflict());
			var reintento = avance.deepCopy().put("total", "4.00");
			assertThat(deserializar(enviarAlta("registros-produccion", reintento.toString(), operador)
					.andExpect(status().isCreated()))).isEqualTo(creado);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM registros_produccion WHERE operacion_orden_id = ?",
				Long.class, UUID.fromString(operacion))).isEqualTo(1L);
	}

	@Test
	void validaVersionDeOperacionYConservaSuIdentidadConAvances() throws Exception {
		String linea = altaLineaPersonal("Línea para validar operaciones con avances");
		String orden = guardarOrdenConLinea(linea, "BORRADOR");
		String version = altaVersionParaOrden(true);
		String otraVersion = altaVersionParaOrden(true);
		String corte = altaOperacionProducto(version, "Corte", 1);
		String empaque = altaOperacionProducto(version, "Empaque", 2);
		String ajena = altaOperacionProducto(otraVersion, "Moldeo", 1);
		var supervisor = usuarioDeArea("supervisor-operacion-avance", areaPruebas, "SUPERVISION_PRODUCCION");
		String ordenRuta = "/api/v1/ordenes-produccion/{id}";
		mvc.perform(put(ordenRuta, orden).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"versionId\":\"%s\"}".formatted(version))).andExpect(status().isOk());
		var datos = jsonMapper.createObjectNode().put("ordenId", orden).put("operacionProductoId", ajena)
				.put("secuencia", 1);
		enviarAlta("operaciones-orden", datos.toString(), supervisor).andExpect(status().isBadRequest());
		datos.put("operacionProductoId", corte);
		String operacion = altaComo("operaciones-orden", datos.toString(), supervisor).path("id").asText();
		String ruta = "/api/v1/operaciones-orden/{id}";
		mvc.perform(put(ruta, operacion).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.deepCopy().put("operacionProductoId", ajena).toString()))
				.andExpect(status().isBadRequest());
		mvc.perform(put(ordenRuta, orden).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"versionId\":\"%s\"}".formatted(otraVersion))).andExpect(status().isConflict());
		mvc.perform(put("/api/v1/operaciones-producto/{id}", corte).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"versionId":"%s","nombre":"Corte","secuencia":2}
						""".formatted(otraVersion))).andExpect(status().isConflict());

		String turno = alta("turnos", """
				{"nombre":"Turno para validar operaciones con avances","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		jdbc.update("UPDATE ordenes_produccion SET estado = 'EN_PRODUCCION' WHERE id = ?", UUID.fromString(orden));
		enviarAlta("registros-produccion", """
				{"operacionOrdenId":"%s","turnoId":"%s","claveOperacion":"%s",
				 "total":50,"aceptadas":50,"rechazadas":0,"pendientes":0}
				""".formatted(operacion, turno, UUID.randomUUID()), user("operador")).andExpect(status().isCreated());
		for (var cambio : List.of(datos.deepCopy().put("operacionProductoId", empaque),
				datos.deepCopy().putNull("operacionProductoId"))) {
			mvc.perform(put(ruta, operacion).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
					.content(cambio.toString())).andExpect(status().isConflict());
		}
		mvc.perform(put(ruta, operacion).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.deepCopy().put("estado", "COMPLETADA").toString()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.operacionProductoId").value(corte));
	}

	@Test
	void conservaLaUnidadDelAvanceAnteCambiosDeCatalogo() throws Exception {
		String orden = guardarOrdenConLinea(altaLineaPersonal("Línea para proteger la unidad"), "EN_PRODUCCION");
		String codigo = "PRUEBA-UNIDAD-" + UUID.randomUUID();
		var productoRequest = jsonMapper.createObjectNode().put("codigo", codigo)
				.put("nombre", "Producto de prueba").put("unidad", "ud").put("activo", true);
		String producto = alta("productos", productoRequest.toString()).path("id").asText();
		var versionRequest = jsonMapper.createObjectNode().put("productoId", producto).put("version", 1);
		String version = alta("versiones-producto", versionRequest.toString()).path("id").asText();
		jdbc.update("UPDATE ordenes_produccion SET version_id = ? WHERE id = ?",
				UUID.fromString(version), UUID.fromString(orden));
		String operacion = altaOperacionDeOrden(orden, version);
		String turno = alta("turnos", """
				{"nombre":"Turno para proteger unidad","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		var operador = user("operador");
		String rutaProducto = "/api/v1/productos/{id}";
		mvc.perform(put(rutaProducto, producto).with(operador).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(productoRequest.deepCopy().put("unidad", "kg").toString()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.unidad").value("kg"));
		var avance = alta("registros-produccion", datosAvance(operacion, turno));

		mvc.perform(put(rutaProducto, producto).with(operador).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(productoRequest.toString())).andExpect(status().isConflict());
		mvc.perform(put(rutaProducto, producto).with(operador).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(productoRequest.deepCopy().put("unidad", "kg").put("nombre", "Nombre corregido").toString()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.unidad").value("kg"));
		String otroProducto = alta("productos", productoRequest.deepCopy().put("codigo", codigo + "-2").toString())
				.path("id").asText();
		String rutaVersion = "/api/v1/versiones-producto/{id}";
		mvc.perform(put(rutaVersion, version).with(operador).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(versionRequest.deepCopy().put("productoId", otroProducto).toString()))
				.andExpect(status().isConflict());
		mvc.perform(get(rutaVersion, version).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.productoId").value(producto));
		mvc.perform(get("/api/v1/registros-produccion/{id}", avance.path("id").asText()).with(operador))
				.andExpect(status().isOk()).andExpect(jsonPath("$.total").value(4));
	}

	@Test
	void exigeOperacionDeCatalogoAntesDelAltaYRespetaLosReintentosHistoricos() throws Exception {
		String orden = guardarOrdenConLinea(altaLineaPersonal("Línea para validar referencia de avance"), "EN_PRODUCCION");
		String version = altaVersionParaOrden(true);
		jdbc.update("UPDATE ordenes_produccion SET version_id = ? WHERE id = ?",
				UUID.fromString(version), UUID.fromString(orden));
		String operacion = alta("operaciones-orden", """
				{"ordenId":"%s","secuencia":1}
				""".formatted(orden)).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno para validar referencia","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		String datos = datosAvance(operacion, turno);
		var operador = user("operador");
		enviarAlta("registros-produccion", datos, operador).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("La operación de la orden debe estar vinculada a una operación del producto."));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM registros_produccion WHERE operacion_orden_id = ?",
				Long.class, UUID.fromString(operacion))).isZero();

		String operacionAjena = altaOperacionProducto(altaVersionParaOrden(true), "Operación de otra versión", 1);
		jdbc.update("UPDATE operaciones_orden SET operacion_producto_id = ? WHERE id = ?",
				UUID.fromString(operacionAjena), UUID.fromString(operacion));
		enviarAlta("registros-produccion", datos, operador).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("La operación del producto debe pertenecer a la versión de la orden."));

		String correcta = altaOperacionProducto(version, "Operación correcta", 1);
		mvc.perform(put("/api/v1/operaciones-orden/{id}", operacion).with(operador).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"ordenId":"%s","operacionProductoId":"%s","secuencia":1}
						""".formatted(orden, correcta))).andExpect(status().isOk());
		var avance = alta("registros-produccion", datos);

		jdbc.update("UPDATE operaciones_orden SET operacion_producto_id = null WHERE id = ?",
				UUID.fromString(operacion));
		assertThat(alta("registros-produccion", datos)).isEqualTo(avance);
	}

	private String altaOperacionDeOrden(String orden, String version) throws Exception {
		String operacionProducto = altaOperacionProducto(version, "Operación de prueba", 1);
		return alta("operaciones-orden", """
				{"ordenId":"%s","operacionProductoId":"%s","secuencia":1}
				""".formatted(orden, operacionProducto)).path("id").asText();
	}

	private static String datosAvance(String operacion, String turno) {
		return """
				{"operacionOrdenId":"%s","turnoId":"%s","claveOperacion":"%s",
				 "total":4,"aceptadas":4,"rechazadas":0,"pendientes":0}
				""".formatted(operacion, turno, UUID.randomUUID());
	}

	@Test
	void consolidaReportesAcumuladosYConservaElHistorial() throws Exception {
		String linea = altaLineaPersonal("Línea para reportar el acumulado");
		String orden = guardarOrdenConLinea(linea, "EN_PRODUCCION");
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo = 100 WHERE id = ?", UUID.fromString(orden));
		var operador = usuarioDeArea("operador-reportes", areaPruebas, "OPERACION");
		var supervisor = usuarioDeArea("supervisor-reportes", areaPruebas, "SUPERVISION_PRODUCCION");
		var ajeno = usuarioDeArea("operador-reportes-ajeno", altaArea("Área ajena de reportes"), "OPERACION");
		String ruta = "/api/v1/ordenes-produccion/{id}/avance";
		String reportes = ruta + "/reportes";
		String turno = alta("turnos", """
				{"nombre":"Turno de reportes","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();

		mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("SIN_OPERACION"));
		String empaque = configurarConsolidacionParaPrueba(orden, supervisor);
		mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("SIN_REPORTES"))
				.andExpect(jsonPath("$.procesadas").isEmpty());

		enviarAlta("registros-produccion", """
				{"operacionOrdenId":"%s","turnoId":"%s","claveOperacion":"%s",
				 "total":100,"aceptadas":95,"rechazadas":5,"pendientes":0}
				""".formatted(empaque, turno, UUID.randomUUID()), operador).andExpect(status().isCreated());
		mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("SIN_REPORTES"));

		var parcial = datosReporteAvance(turno, 0, 40, 36, 2, false).put("pendientes", 2);
		enviarReporteAvance(orden, parcial.toString(), supervisor).andExpect(status().isForbidden());
		enviarReporteAvance(orden, parcial.toString(), ajeno).andExpect(status().isNotFound());
		mvc.perform(get(reportes, orden).with(ajeno)).andExpect(status().isNotFound());
		enviarReporteAvance(orden, parcial.toString(), operador).andExpect(status().isCreated())
				.andExpect(jsonPath("$.revision").value(1))
				.andExpect(jsonPath("$.responsableId").isNotEmpty())
				.andExpect(jsonPath("$.registradoEn").isNotEmpty());
		mvc.perform(put("/api/v1/ordenes-produccion/{id}/operacion-consolidacion", orden)
				.with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"operacionOrdenId\":null}")).andExpect(status().isConflict());
		mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PARCIAL"))
				.andExpect(jsonPath("$.operacionOrdenId").value(empaque))
				.andExpect(jsonPath("$.procesadas").value(40))
				.andExpect(jsonPath("$.pendientes").value(2))
				.andExpect(jsonPath("$.aceptadasFaltantes").value(64));
		enviarReporteAvance(orden, datosReporteAvance(turno, 1, 30, 28, 2, false).toString(), operador)
				.andExpect(status().isConflict());
		var revierteDescartes = datosReporteAvance(turno, 1, 40, 36, 0, false).put("pendientes", 4);
		enviarReporteAvance(orden, revierteDescartes.toString(), operador)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Reducir los descartes registrados requiere una corrección."));

		var confirmacion = datosReporteAvance(turno, 1, 100, 95, 5, true)
				.put("descripcion", "Incluye cinco descartes de corte");
		jdbc.update("UPDATE ordenes_produccion SET estado = 'FINALIZADA' WHERE id = ?", UUID.fromString(orden));
		enviarReporteAvance(orden, datosReporteAvance(turno, 1, 50, 48, 2, false).toString(), operador)
				.andExpect(status().isConflict());
		var finalConPendientes = confirmacion.deepCopy().put("aceptadas", 90).put("pendientes", 5);
		enviarReporteAvance(orden, finalConPendientes.toString(), operador)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Se deben resolver las unidades pendientes antes de confirmar el resultado final."));
		enviarReporteAvance(orden, confirmacion.deepCopy().put("aceptadas", 99).put("rechazadas", 1).toString(), operador)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Reducir los descartes registrados requiere una corrección."));
		var finalGuardado = deserializar(enviarReporteAvance(orden, confirmacion.toString(), operador)
				.andExpect(status().isCreated()));
		enviarReporteAvance(orden, datosReporteAvance(turno, 2, 100, 95, 5, true).toString(), operador)
				.andExpect(status().isConflict());
		jdbc.update("UPDATE ordenes_produccion SET estado = 'CERRADA' WHERE id = ?", UUID.fromString(orden));
		assertThat(deserializar(enviarReporteAvance(orden, confirmacion.toString(), operador)
				.andExpect(status().isCreated()))).isEqualTo(finalGuardado);
		mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("CONFIRMADO"))
				.andExpect(jsonPath("$.revision").value(2))
				.andExpect(jsonPath("$.procesadas").value(100))
				.andExpect(jsonPath("$.aceptadas").value(95))
				.andExpect(jsonPath("$.rechazadas").value(5))
				.andExpect(jsonPath("$.pendientes").value(0))
				.andExpect(jsonPath("$.aceptadasFaltantes").value(5));
		mvc.perform(get(reportes, orden).with(operador)).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(2))
				.andExpect(jsonPath("$.content[0].descripcion").value("Incluye cinco descartes de corte"))
				.andExpect(jsonPath("$.content[1].procesadas").value(40));

		Instant ahora = Instant.now();
		var programacion = jsonMapper.createObjectNode();
		programacion.putObject("nuevo").put("lineaId", linea).put("turnoId", turno)
				.put("inicioProgramado", ahora.minusSeconds(120).toString()).put("finProgramado", ahora.minusSeconds(60).toString());
		jdbc.update("""
				INSERT INTO eventos_orden (id, orden_id, tipo, detalle, ocurrido_en)
				VALUES (?, ?, 'PROGRAMACION_CONFIRMADA', cast(? AS jsonb), ?)
				""", UUID.randomUUID(), UUID.fromString(orden), programacion.toString(), Timestamp.from(ahora.minusSeconds(180)));
		mvc.perform(get("/api/v1/indicadores-operacion").with(supervisor).param("lineaId", linea)
				.param("desde", ahora.minusSeconds(240).toString()).param("hasta", ahora.plusSeconds(60).toString()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.produccion[0].real.valor").value(95))
				.andExpect(jsonPath("$.produccion[0].conteos.reporteFinal").value(1));
	}

	@Test
	void permiteUnReporteFinalDirectoYResuelveDosEnviosConcurrentes() throws Exception {
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea para confirmar el reporte en paralelo"));
		configurarConsolidacionParaPrueba(orden, user("operador"));
		String turno = alta("turnos", """
				{"nombre":"Turno de confirmación concurrente","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		var segundoOperador = usuarioDeArea("operador-concurrente-reportes", areaPruebas, "OPERACION");
		var primerReporte = datosReporteAvance(turno, 0, 100, 95, 5, true);
		var segundoReporte = datosReporteAvance(turno, 0, 100, 96, 4, true);
		for (String estado : List.of("BORRADOR", "PROGRAMADA", "PAUSADA")) {
			jdbc.update("UPDATE ordenes_produccion SET estado = ? WHERE id = ?", estado, UUID.fromString(orden));
			enviarReporteAvance(orden, primerReporte.toString(), user("operador"))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail")
							.value("Solo se puede confirmar el resultado de una orden en producción o finalizada."));
		}
		jdbc.update("UPDATE ordenes_produccion SET estado = 'EN_PRODUCCION' WHERE id = ?", UUID.fromString(orden));
		CyclicBarrier barrera = new CyclicBarrier(2);
		java.util.concurrent.Callable<Integer> primero = () -> {
			barrera.await(10, TimeUnit.SECONDS);
			return enviarReporteAvance(orden, primerReporte.toString(), user("operador"))
					.andReturn().getResponse().getStatus();
		};
		java.util.concurrent.Callable<Integer> segundo = () -> {
			barrera.await(10, TimeUnit.SECONDS);
			return enviarReporteAvance(orden, segundoReporte.toString(), segundoOperador)
					.andReturn().getResponse().getStatus();
		};
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var resultados = ejecutor.invokeAll(List.of(primero, segundo), 15, TimeUnit.SECONDS);
			assertThat(List.of(resultados.get(0).get(), resultados.get(1).get())).containsExactlyInAnyOrder(201, 409);
		}
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/avance/reportes", orden).with(user("operador")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].resultadoFinal").value(true));
	}

	@Test
	void protegeElCatalogoCuandoLaOrdenSoloTieneUnReporteAcumulado() throws Exception {
		String orden = guardarOrdenConLinea(altaLineaPersonal("Línea para proteger catálogo del reporte"), "EN_PRODUCCION");
		var supervisor = user("operador");
		String operacion = configurarConsolidacionParaPrueba(orden, supervisor);
		UUID operacionId = UUID.fromString(operacion);
		UUID operacionProducto = jdbc.queryForObject(
				"SELECT operacion_producto_id FROM operaciones_orden WHERE id = ?", UUID.class, operacionId);
		UUID version = jdbc.queryForObject(
				"SELECT version_id FROM ordenes_produccion WHERE id = ?", UUID.class, UUID.fromString(orden));
		UUID producto = jdbc.queryForObject(
				"SELECT producto_id FROM versiones_producto WHERE id = ?", UUID.class, version);
		String turno = alta("turnos", """
				{"nombre":"Turno para proteger catálogo del reporte","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		var reporte = datosReporteAvance(turno, 0, 4, 4, 0, false);
		jdbc.update("UPDATE operaciones_orden SET operacion_producto_id = null WHERE id = ?", operacionId);
		enviarReporteAvance(orden, reporte.toString(), supervisor).andExpect(status().isConflict());
		jdbc.update("UPDATE operaciones_orden SET operacion_producto_id = ? WHERE id = ?", operacionProducto, operacionId);
		enviarReporteAvance(orden, reporte.toString(), supervisor).andExpect(status().isCreated());

		var productoActual = deserializar(mvc.perform(get("/api/v1/productos/{id}", producto).with(supervisor))
				.andExpect(status().isOk()));
		mvc.perform(put("/api/v1/productos/{id}", producto).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"codigo":"%s","nombre":"Producto de prueba","unidad":"kg","activo":true}
						""".formatted(productoActual.path("codigo").asText()))).andExpect(status().isConflict());
		mvc.perform(put("/api/v1/versiones-producto/{id}", version).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}")).andExpect(status().isConflict());
	}

	@Test
	void confirmacionGlobalBloqueaAltasEnTodasLasOperacionesYPreservaReintentos() throws Exception {
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea con resultado global confirmado"));
		var actor = user("operador");
		String empaque = configurarConsolidacionParaPrueba(orden, actor);
		String version = jdbc.queryForObject("SELECT version_id FROM ordenes_produccion WHERE id = ?",
				UUID.class, UUID.fromString(orden)).toString();
		String corteProducto = altaOperacionProducto(version, "Corte antes del empaque", 2);
		String corte = alta("operaciones-orden", """
				{"ordenId":"%s","operacionProductoId":"%s","secuencia":2}
				""".formatted(orden, corteProducto)).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno para cerrar el acumulado","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		jdbc.update("UPDATE ordenes_produccion SET estado = 'EN_PRODUCCION' WHERE id = ?", UUID.fromString(orden));

		var parcial = datosReporteAvance(turno, 0, 30, 30, 0, false);
		enviarReporteAvance(orden, parcial.toString(), actor).andExpect(status().isCreated());
		String avance = datosAvance(corte, turno);
		var original = alta("registros-produccion", avance);

		var resultadoFinal = datosReporteAvance(turno, 1, 40, 40, 0, true);
		enviarReporteAvance(orden, resultadoFinal.toString(), actor).andExpect(status().isCreated());
		for (String operacion : List.of(corte, empaque)) {
			enviarAlta("registros-produccion", datosAvance(operacion, turno), actor)
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value("La orden ya tiene un resultado global confirmado."));
		}
		assertThat(alta("registros-produccion", avance)).isEqualTo(original);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM registros_produccion WHERE operacion_orden_id IN (?, ?)",
				Long.class, UUID.fromString(corte), UUID.fromString(empaque))).isEqualTo(1L);
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/avance", orden).with(actor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CONFIRMADO"))
				.andExpect(jsonPath("$.procesadas").value(40));
	}

	@Test
	void permiteRetirarLaConsolidacionYEliminarUnaOrdenSinReportes() throws Exception {
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea con operación sin reportes"));
		var supervisor = user("operador");
		String operacion = configurarConsolidacionParaPrueba(orden, supervisor);
		String ruta = "/api/v1/ordenes-produccion/{id}/operacion-consolidacion";

		mvc.perform(put(ruta, orden).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/avance", orden).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.operacionOrdenId").value(operacion));
		for (int intento = 0; intento < 2; intento++) {
			mvc.perform(put(ruta, orden).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
					.content("{\"operacionOrdenId\":null}")).andExpect(status().isNoContent());
		}
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/avance", orden).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("SIN_OPERACION"));
		mvc.perform(delete("/api/v1/operaciones-orden/{id}", operacion).with(supervisor).with(csrf()))
				.andExpect(status().isNoContent());
		mvc.perform(delete("/api/v1/ordenes-produccion/{id}", orden).with(supervisor).with(csrf()))
				.andExpect(status().isNoContent());
	}

	@Test
	void contabilizaMovimientosUnaVezYLimitaLasSalidasYDevoluciones() throws Exception {
		var inventario = usuarioDeArea("inventario-movimientos", altaArea("Área de movimientos"), "INVENTARIO");
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID(), lote = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, codigo, unidad, activo, requiere_lote) VALUES (?, ?, 'g', true, true)",
				articulo, "MOV-" + articulo);
		jdbc.update("INSERT INTO almacenes (id, nombre, activo) VALUES (?, 'Principal', true)", almacen);
		jdbc.update("INSERT INTO lotes (id, articulo_id, codigo) VALUES (?, ?, 'A')", lote, articulo);
		String recurso = "movimientos-inventario";
		String entrada = datosMovimiento("ENTRADA", articulo, almacen, lote, 100, UUID.randomUUID());
		var recibida = altaComo(recurso, entrada, inventario);
		enviarAlta(recurso, datosMovimiento("ENTRADA", articulo, UUID.randomUUID(), lote, 10, UUID.randomUUID()),
				inventario).andExpect(status().isNotFound());
		String articuloEditado = """
				{"codigo":"%s","nombre":"Material de prueba","categoria":"Materia prima","unidad":"kg"}
				""".formatted("MOV-" + articulo);
		mvc.perform(put("/api/v1/articulos/{id}", articulo).with(inventario).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(articuloEditado))
				.andExpect(status().isConflict());
		mvc.perform(put("/api/v1/articulos/{id}", articulo).with(inventario).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(articuloEditado.replace("\"kg\"", "\"g\"")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.unidad").value("g"));
		mvc.perform(put("/api/v1/articulos/{id}", articulo).with(inventario).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(articuloEditado.replace("\"kg\"}", "\"g\",\"requiereLote\":false}")))
				.andExpect(status().isConflict());
		assertThat(altaComo(recurso, entrada, inventario)).isEqualTo(recibida);
		enviarAlta(recurso, entrada.replace("\"cantidad\":100", "\"cantidad\":101"), inventario)
				.andExpect(status().isConflict());
		enviarAlta(recurso, datosMovimiento("SALIDA", articulo, almacen, lote, 0, UUID.randomUUID()), inventario)
				.andExpect(status().isBadRequest());
		jdbc.update("INSERT INTO reservas_materiales (id, articulo_id, almacen_id, lote_id, cantidad, estado) "
				+ "VALUES (?, ?, ?, ?, 20, 'ACTIVA')", UUID.randomUUID(), articulo, almacen, lote);
		jdbc.update("INSERT INTO bloqueos_lote (id, lote_id, cantidad) VALUES (?, ?, 10)", UUID.randomUUID(), lote);
		UUID otroAlmacen = UUID.randomUUID();
		jdbc.update("INSERT INTO almacenes (id, nombre, activo) VALUES (?, 'Secundario', true)", otroAlmacen);
		altaComo(recurso, datosMovimiento("ENTRADA", articulo, otroAlmacen, lote, 10, UUID.randomUUID()), inventario);
		enviarAlta(recurso, datosMovimiento("SALIDA", articulo, otroAlmacen, lote, 1, UUID.randomUUID()), inventario)
				.andExpect(status().isConflict());
		enviarAlta(recurso, datosMovimiento("SALIDA", articulo, almacen, lote, 71, UUID.randomUUID()), inventario)
				.andExpect(status().isConflict());
		String salida = datosMovimiento("SALIDA", articulo, almacen, lote, 70, UUID.randomUUID());
		var entregada = altaComo(recurso, salida, inventario);
		assertThat(altaComo(recurso, salida, inventario)).isEqualTo(entregada);
		enviarAlta(recurso, datosMovimiento("SALIDA", articulo, almacen, lote, 1, UUID.randomUUID()), inventario)
				.andExpect(status().isConflict());
		String origen = entregada.path("id").asText();
		String devolucion = agregarCampo(datosMovimiento("DEVOLUCION", articulo, almacen, lote, 70, UUID.randomUUID()),
				"movimientoOrigenId", origen);
		jdbc.update("UPDATE articulos SET activo = false WHERE id = ?", articulo);
		var devuelta = altaComo(recurso, devolucion, inventario);
		assertThat(altaComo(recurso, devolucion, inventario)).isEqualTo(devuelta);
		jdbc.update("UPDATE articulos SET activo = true WHERE id = ?", articulo);
		enviarAlta(recurso, agregarCampo(datosMovimiento("DEVOLUCION", articulo, almacen, lote, 1, UUID.randomUUID()),
				"movimientoOrigenId", origen), inventario).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/" + recurso + "/{id}", devuelta.path("id").asText()).with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.movimientoOrigenId").value(origen));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE articulo_id = ? AND almacen_id = ?",
				Long.class, articulo, almacen)).isEqualTo(3L);

		var barrera = new CyclicBarrier(2);
		String salidaConcurrente = datosMovimiento("SALIDA", articulo, almacen, lote, 40, UUID.randomUUID());
		java.util.concurrent.Callable<String> enviar = () -> {
			barrera.await(10, TimeUnit.SECONDS);
			return altaComo(recurso, salidaConcurrente, inventario).path("id").asText();
		};
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var primero = ejecutor.submit(enviar);
			var segundo = ejecutor.submit(enviar);
			assertThat(primero.get(15, TimeUnit.SECONDS)).isEqualTo(segundo.get(15, TimeUnit.SECONDS));
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE articulo_id = ? AND almacen_id = ?",
				Long.class, articulo, almacen)).isEqualTo(4L);
		enviarAlta(recurso, datosMovimiento("SALIDA", articulo, almacen, lote, 31, UUID.randomUUID()), inventario)
				.andExpect(status().isConflict());
	}

	@Test
	void descuentaLaReservaSinLoteSoloDelSaldoGlobal() throws Exception {
		var inventario = usuarioDeArea("inventario-reserva-global", altaArea("Área de reserva global"), "INVENTARIO");
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID(), loteA = UUID.randomUUID(), loteB = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, true)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO lotes (id, articulo_id) VALUES (?, ?), (?, ?)", loteA, articulo, loteB, articulo);
		String recurso = "movimientos-inventario";
		altaComo(recurso, datosMovimiento("ENTRADA", articulo, almacen, loteA, 100, UUID.randomUUID()), inventario);
		altaComo(recurso, datosMovimiento("ENTRADA", articulo, almacen, loteB, 100, UUID.randomUUID()), inventario);
		jdbc.update("INSERT INTO reservas_materiales (id, articulo_id, almacen_id, cantidad, estado) "
				+ "VALUES (?, ?, ?, 150, 'ACTIVA')", UUID.randomUUID(), articulo, almacen);
		altaComo(recurso, datosMovimiento("SALIDA", articulo, almacen, loteA, 50, UUID.randomUUID()), inventario);
		enviarAlta(recurso, datosMovimiento("SALIDA", articulo, almacen, loteB, 1, UUID.randomUUID()), inventario)
				.andExpect(status().isConflict());
	}

	@Test
	void exigeElAmbitoCompletoDeLaIntervencionEnAltasEHistorial() throws Exception {
		String areaMaquina = altaArea("Área de máquina para movimientos");
		String areaTecnico = altaArea("Área de técnico para movimientos");
		String usuario = altaUsuario("inventario-ambito-intervencion", areaMaquina, true);
		asignarRol(usuario, "INVENTARIO");
		var inventario = user("inventario-ambito-intervencion");
		UUID linea = UUID.randomUUID(), maquina = UUID.randomUUID(), tecnico = UUID.randomUUID();
		UUID intervencion = UUID.randomUUID(), articulo = UUID.randomUUID(), almacen = UUID.randomUUID();
		UUID lote = UUID.randomUUID();
		jdbc.update("INSERT INTO lineas (id, area_id) VALUES (?, ?)", linea, UUID.fromString(areaMaquina));
		jdbc.update("INSERT INTO maquinas (id, linea_id) VALUES (?, ?)", maquina, linea);
		jdbc.update("INSERT INTO personas (id, area_id) VALUES (?, ?)", tecnico, UUID.fromString(areaTecnico));
		jdbc.update("INSERT INTO intervenciones (id, maquina_id, tecnico_id) VALUES (?, ?, ?)", intervencion, maquina, tecnico);
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, true)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO lotes (id, articulo_id) VALUES (?, ?)", lote, articulo);
		String recurso = "movimientos-inventario";
		altaComo(recurso, datosMovimiento("ENTRADA", articulo, almacen, lote, 10, UUID.randomUUID()), inventario);
		String salida = agregarCampo(datosMovimiento("SALIDA", articulo, almacen, lote, 5, UUID.randomUUID()),
				"intervencionId", intervencion.toString());
		enviarAlta(recurso, salida, inventario).andExpect(status().isNotFound());

		jdbc.update("UPDATE usuarios SET areas_ids = ARRAY[?, ?] WHERE id = ?",
				UUID.fromString(areaMaquina), UUID.fromString(areaTecnico), UUID.fromString(usuario));
		String salidaId = altaComo(recurso, salida, inventario).path("id").asText();
		jdbc.update("UPDATE intervenciones SET estado = 'COMPLETADA' WHERE id = ?", intervencion);
		enviarAlta(recurso, agregarCampo(datosMovimiento("SALIDA", articulo, almacen, lote, 1, UUID.randomUUID()),
				"intervencionId", intervencion.toString()), inventario).andExpect(status().isConflict());
		String devolucion = agregarCampo(datosMovimiento("DEVOLUCION", articulo, almacen, lote, 1, UUID.randomUUID()),
				"movimientoOrigenId", salidaId);
		String devolucionId = altaComo(recurso, devolucion, inventario).path("id").asText();
		jdbc.update("UPDATE movimientos_inventario SET intervencion_id = NULL WHERE id = ?", UUID.fromString(devolucionId));
		String ruta = "/api/v1/" + recurso;
		mvc.perform(get(ruta + "/{id}", salidaId).with(inventario)).andExpect(status().isOk());
		mvc.perform(get(ruta + "/{id}", devolucionId).with(inventario)).andExpect(status().isOk());

		jdbc.update("UPDATE usuarios SET areas_ids = ARRAY[?] WHERE id = ?",
				UUID.fromString(areaMaquina), UUID.fromString(usuario));
		enviarAlta(recurso, devolucion, inventario).andExpect(status().isNotFound());
		mvc.perform(get(ruta + "/{id}", salidaId).with(inventario)).andExpect(status().isNotFound());
		mvc.perform(get(ruta + "/{id}", devolucionId).with(inventario)).andExpect(status().isNotFound());
		String listado = mvc.perform(get(ruta).with(inventario)).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		assertThat(listado).doesNotContain(salidaId, devolucionId);
	}

	@Test
	void conservaElArticuloDeUnLoteDesdeSuPrimerMovimiento() throws Exception {
		var inventario = usuarioDeArea("inventario-articulo-lote", areaPruebas, "INVENTARIO");
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea de origen del lote de inventario"));
		UUID origen = UUID.randomUUID(), articulo = UUID.randomUUID(), otroArticulo = UUID.randomUUID();
		UUID lote = UUID.randomUUID(), almacen = UUID.randomUUID();
		jdbc.update("INSERT INTO operaciones_orden (id, orden_id) VALUES (?, ?)", origen, UUID.fromString(orden));
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, true), (?, true, true)",
				articulo, otroArticulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO lotes (id, articulo_id, operacion_origen_id) VALUES (?, ?, ?)", lote, articulo, origen);
		String editar = """
				{"articuloId":"%s","operacionOrigenId":"%s","codigo":"Lote corregido"}
				""";
		mvc.perform(put("/api/v1/lotes/{id}", lote).with(inventario).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(editar.formatted(otroArticulo, origen))).andExpect(status().isOk());
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", otroArticulo, almacen, lote, 100,
				UUID.randomUUID()), inventario);
		mvc.perform(put("/api/v1/lotes/{id}", lote).with(inventario).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(editar.formatted(articulo, origen))).andExpect(status().isConflict());
		altaComo("movimientos-inventario", datosMovimiento("SALIDA", otroArticulo, almacen, lote, 50,
				UUID.randomUUID()), inventario);
	}

	@Test
	void consultaExistenciasYSeparaSaldosVerificadosDeReservasSinLote() throws Exception {
		String area = altaArea("Área consulta inventario");
		var inventario = usuarioDeArea("inventario-consulta-saldos", area, "INVENTARIO");
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID();
		UUID lote = UUID.randomUUID(), articuloSinLote = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, unidad, requiere_lote, activo) VALUES (?, 'ud', true, true), (?, 'kg', false, true)",
				articulo, articuloSinLote);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO lotes (id, articulo_id) VALUES (?, ?)", lote, articulo);
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", articulo, almacen, lote, 100, UUID.randomUUID()), inventario);
		altaComo("movimientos-inventario", """
				{"tipo":"ENTRADA","articuloId":"%s","almacenId":"%s","cantidad":15,"claveOperacion":"%s"}
				""".formatted(articuloSinLote, almacen, UUID.randomUUID()), inventario);
		UUID bloqueo = UUID.randomUUID();
		jdbc.update("INSERT INTO bloqueos_lote (id, lote_id, cantidad) VALUES (?, ?, 20)", bloqueo, lote);
		jdbc.update("INSERT INTO disposiciones_lote (id, bloqueo_id, cantidad, decision) VALUES (?, ?, 5, 'LIBERACION')",
				UUID.randomUUID(), bloqueo);

		String ruta = "/api/v1/existencias-inventario";
		var primera = consultarExistencias(ruta, inventario);
		var saldo = saldoDe(primera, articulo, "LOTE");
		assertThat(saldo.path("existentes").asInt()).isEqualTo(100);
		assertThat(saldo.path("existentesExactos").asText()).isEqualTo("100");
		assertThat(saldo.path("bloqueoGlobalAplicable").asInt()).isEqualTo(15);
		assertThat(saldo.path("disponibles").asInt()).isEqualTo(85);
		assertThat(saldo.path("estado").asText()).isEqualTo("VERIFICADO");
		assertThat(saldoDe(primera, articuloSinLote, "SIN_LOTE").path("disponibles").asInt()).isEqualTo(15);
		UUID lineaReserva = UUID.randomUUID();
		jdbc.update("INSERT INTO lineas (id, area_id) VALUES (?, ?)", lineaReserva, UUID.fromString(area));
		String ordenReserva = guardarOrdenProgramada(lineaReserva.toString());
		enviarAlta("reservas-materiales", """
				{"ordenId":"%s","articuloId":"%s","almacenId":"%s","loteId":"%s","cantidad":86,"estado":"ACTIVA"}
				""".formatted(ordenReserva, articulo, almacen, lote), inventario).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("La reserva supera la cantidad utilizable verificable."));
		jdbc.update("INSERT INTO reservas_materiales (id, articulo_id, almacen_id, lote_id, cantidad, estado) "
				+ "VALUES (?, ?, ?, ?, 30, 'ACTIVA'), (?, ?, ?, NULL, 10, 'ACTIVA')",
				UUID.randomUUID(), articulo, almacen, lote, UUID.randomUUID(), articulo, almacen);
		var segunda = consultarExistencias(ruta, inventario);
		var disponibleConReservas = saldoDe(segunda, articulo, "LOTE");
		assertThat(disponibleConReservas.path("reservadas").asInt()).isEqualTo(30);
		assertThat(disponibleConReservas.path("estado").asText()).isEqualTo("NO_VERIFICADO");
		assertThat(disponibleConReservas.path("disponibles").isNull()).isTrue();
		assertThat(disponibleConReservas.path("deficit").isNull()).isTrue();
		assertThat(disponibleConReservas.path("minimoGarantizado").asInt()).isEqualTo(45);
		var resumen = saldoDe(segunda, articulo, "RESERVA_SIN_LOTE_ASIGNADO");
		assertThat(resumen.path("reservadas").asInt()).isEqualTo(10);
		assertThat(resumen.path("estado").asText()).isEqualTo("NO_VERIFICADO");
		assertThat(resumen.path("disponibles").isNull()).isTrue();
		assertThat(resumen.path("deficit").isNull()).isTrue();
		assertThat(resumen.path("minimoGarantizado").asInt()).isEqualTo(45);
		mvc.perform(get(ruta).with(usuarioDeArea("operario-sin-inventario", area, "OPERACION")))
				.andExpect(status().isForbidden());
		mvc.perform(get(ruta).param("size", "1").with(inventario)).andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(1));
		mvc.perform(get(ruta).param("articuloId", articulo.toString()).param("size", "1").with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
				.andExpect(jsonPath("$.page.totalPages").value(2));
		mvc.perform(get(ruta).param("almacenId", almacen.toString()).with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(3));
		mvc.perform(get(ruta).param("loteId", lote.toString()).with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].loteId").value(lote.toString()))
				.andExpect(jsonPath("$.content[0].estado").value("NO_VERIFICADO"))
				.andExpect(jsonPath("$.content[0].minimoGarantizado").value(45));
		mvc.perform(get(ruta).param("articuloId", articulo.toString()).param("almacenId", almacen.toString())
				.param("loteId", lote.toString()).with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1));
		mvc.perform(get(ruta).param("articuloId", articuloSinLote.toString())
				.param("loteId", lote.toString()).with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0))
				.andExpect(jsonPath("$.content").isEmpty());
		mvc.perform(get(ruta).param("loteId", "invalido").with(inventario)).andExpect(status().isBadRequest());
	}

	@Test
	void inventarioConservaLaRepresentacionExactaDeCantidadesGrandes() throws Exception {
		String area = altaArea("Área para precisión de inventario");
		var actor = usuarioDeArea("inventario-precision-exacta", area, "INVENTARIO");
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, nombre, unidad, requiere_lote, activo) VALUES (?, 'Precisión', 'kg', false, true)", articulo);
		jdbc.update("INSERT INTO almacenes (id, nombre, activo) VALUES (?, 'Precisión', true)", almacen);
		String cantidad = "1234567890123456.123456";
		var entrada = altaComo("movimientos-inventario", """
				{"tipo":"ENTRADA","articuloId":"%s","almacenId":"%s","cantidad":"%s","claveOperacion":"%s"}
				""".formatted(articulo, almacen, cantidad, UUID.randomUUID()), actor);
		assertThat(entrada.path("cantidadExacta").asText()).isEqualTo(cantidad);
		var saldo = saldoDe(consultarExistencias("/api/v1/existencias-inventario", actor), articulo, "SIN_LOTE");
		assertThat(saldo.path("existentesExactos").asText()).isEqualTo(cantidad);
		assertThat(saldo.path("disponiblesExactos").asText()).isEqualTo(cantidad);
	}

	@Test
	void consultaExistenciasConReservaSinLoteVerificaSoloElTotalDelAlmacen() throws Exception {
		var inventario = usuarioDeArea("inventario-reserva-pendiente", areaPruebas, "INVENTARIO");
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID(), reserva = UUID.randomUUID();
		UUID loteA = UUID.randomUUID(), loteB = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, true)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		for (UUID lote : java.util.List.of(loteA, loteB)) {
			jdbc.update("INSERT INTO lotes (id, articulo_id) VALUES (?, ?)", lote, articulo);
			altaComo("movimientos-inventario", datosMovimiento("ENTRADA", articulo, almacen, lote, 100,
					UUID.randomUUID()), inventario);
		}
		jdbc.update("INSERT INTO reservas_materiales (id, articulo_id, almacen_id, cantidad, estado)"
				+ " VALUES (?, ?, ?, 60, 'ACTIVA')", reserva, articulo, almacen);
		String ruta = "/api/v1/existencias-inventario";
		var resumen = saldoDe(consultarExistencias(ruta + "?articuloId=" + articulo, inventario),
				articulo, "RESERVA_SIN_LOTE_ASIGNADO");
		assertThat(resumen.path("estado").asText()).isEqualTo("VERIFICADO");
		assertThat(resumen.path("disponibles").asInt()).isEqualTo(140);
		for (UUID lote : java.util.List.of(loteA, loteB)) {
			var fila = saldoDe(consultarExistencias(ruta + "?loteId=" + lote, inventario), articulo, "LOTE");
			assertThat(fila.path("estado").asText()).isEqualTo("NO_VERIFICADO");
			assertThat(fila.path("disponibles").isNull()).isTrue();
			assertThat(fila.path("deficit").isNull()).isTrue();
			assertThat(fila.path("minimoGarantizado").asInt()).isEqualTo(100);
		}
		jdbc.update("UPDATE reservas_materiales SET lote_id = ? WHERE id = ?", loteA, reserva);
		var asignado = saldoDe(consultarExistencias(ruta + "?loteId=" + loteA, inventario), articulo, "LOTE");
		assertThat(asignado.path("estado").asText()).isEqualTo("VERIFICADO");
		assertThat(asignado.path("disponibles").asInt()).isEqualTo(40);
	}

	@Test
	void consultaExistenciasRespetaBloqueoGlobalYLimiteDelAlmacen() throws Exception {
		var inventario = usuarioDeArea("inventario-limite-almacen", areaPruebas, "INVENTARIO");
		UUID articulo = UUID.randomUUID(), almacenX = UUID.randomUUID(), almacenY = UUID.randomUUID();
		UUID loteA = UUID.randomUUID(), loteB = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, true)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true), (?, true)", almacenX, almacenY);
		jdbc.update("INSERT INTO lotes (id, articulo_id) VALUES (?, ?), (?, ?)", loteA, articulo, loteB, articulo);
		String movimientos = "movimientos-inventario";
		String ruta = "/api/v1/existencias-inventario";
		altaComo(movimientos, datosMovimiento("ENTRADA", articulo, almacenX, loteA, 110, UUID.randomUUID()), inventario);
		altaComo(movimientos, datosMovimiento("ENTRADA", articulo, almacenY, loteB, 30, UUID.randomUUID()), inventario);
		jdbc.update("INSERT INTO bloqueos_lote (id, lote_id, cantidad) VALUES (?, ?, 20)", UUID.randomUUID(), loteB);

		mvc.perform(get(ruta).param("loteId", loteA.toString()).with(inventario)).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].disponibles").value(110));
		altaComo(movimientos, datosMovimiento("SALIDA", articulo, almacenX, loteA, 10, UUID.randomUUID()), inventario);
		altaComo(movimientos, datosMovimiento("ENTRADA", articulo, almacenX, loteB, 5, UUID.randomUUID()), inventario);

		mvc.perform(get(ruta).param("loteId", loteB.toString()).with(inventario)).andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[*].bloqueadas", org.hamcrest.Matchers.containsInAnyOrder(0, 0)))
				.andExpect(jsonPath("$.content[*].bloqueoGlobalAplicable", org.hamcrest.Matchers.containsInAnyOrder(20, 20)))
				.andExpect(jsonPath("$.content[*].deficit", org.hamcrest.Matchers.containsInAnyOrder(0, 15)));
		mvc.perform(get(ruta).param("loteId", loteA.toString()).with(inventario)).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].disponibles").value(85));
		enviarAlta(movimientos, datosMovimiento("SALIDA", articulo, almacenX, loteA, 86, UUID.randomUUID()), inventario)
				.andExpect(status().isConflict());
		altaComo(movimientos, datosMovimiento("SALIDA", articulo, almacenX, loteA, 85, UUID.randomUUID()), inventario);

		mvc.perform(get(ruta).param("loteId", loteA.toString()).param("page", "10").with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty())
				.andExpect(jsonPath("$.page.totalElements").value(1));
	}

	@Test
	void consultaExistenciasRespetaAreaYIdentificaStockHistorico() throws Exception {
		String area = altaArea("Área del lote de existencias");
		var conAcceso = usuarioDeArea("inventario-area-lote", area, "INVENTARIO");
		var sinAcceso = usuarioDeArea("inventario-otra-area-lote", areaPruebas, "INVENTARIO");
		UUID linea = UUID.randomUUID(), operacion = UUID.randomUUID();
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID(), lote = UUID.randomUUID();
		jdbc.update("INSERT INTO lineas (id, area_id) VALUES (?, ?)", linea, UUID.fromString(area));
		String orden = guardarOrdenProgramada(linea.toString());
		jdbc.update("INSERT INTO operaciones_orden (id, orden_id) VALUES (?, ?)", operacion, UUID.fromString(orden));
		jdbc.update("INSERT INTO articulos (id, requiere_lote, activo) VALUES (?, false, true)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		altaComo("movimientos-inventario", """
				{"tipo":"ENTRADA","articuloId":"%s","almacenId":"%s","cantidad":5,"claveOperacion":"%s"}
				""".formatted(articulo, almacen, UUID.randomUUID()), conAcceso);
		jdbc.update("UPDATE articulos SET requiere_lote = true WHERE id = ?", articulo);
		jdbc.update("INSERT INTO lotes (id, articulo_id, operacion_origen_id) VALUES (?, ?, ?)", lote, articulo, operacion);
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", articulo, almacen, lote, 10,
				UUID.randomUUID()), conAcceso);

		String ruta = "/api/v1/existencias-inventario";
		mvc.perform(get(ruta).param("loteId", lote.toString()).with(sinAcceso))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
		mvc.perform(get(ruta).param("articuloId", articulo.toString()).param("sort", "articuloId").with(conAcceso))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[?(@.alcance == 'STOCK_HISTORICO_SIN_LOTE')].existentes",
						org.hamcrest.Matchers.contains(5)));
	}

	@Test
	@org.springframework.transaction.annotation.Transactional
	void consultaExistenciasMarcaDatosHistoricosInvalidos() throws Exception {
		var inventario = usuarioDeArea("inventario-historico-invalido", areaPruebas, "INVENTARIO");
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, false)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		// La transacción de la prueba revierte tanto el dato histórico como el cambio de restricción.
		jdbc.execute("ALTER TABLE movimientos_inventario DROP CONSTRAINT ck_movimiento_cantidad_positiva");
		jdbc.update("INSERT INTO movimientos_inventario (id, articulo_id, almacen_id, tipo, cantidad)"
				+ " VALUES (?, ?, ?, 'ENTRADA', -1)", UUID.randomUUID(), articulo, almacen);

		String ruta = "/api/v1/existencias-inventario";
		var listado = consultarExistencias(ruta + "?articuloId=" + articulo + "&ocultarEnCero=true", inventario);
		var existencia = saldoDe(listado, articulo, "SIN_LOTE");
		assertThat(existencia.path("estado").asText()).isEqualTo("NO_VERIFICADO");
		assertThat(existencia.path("existentes").isNull()).isTrue();
		assertThat(existencia.path("disponibles").isNull()).isTrue();
		assertThat(existencia.path("minimoGarantizado").isNull()).isTrue();
	}

	@Test
	void consultaExistenciasVaciaParaUsuarioSinAreas() throws Exception {
		String usuarioSinAreas = altaUsuario("inventario-sin-areas", areaPruebas, true);
		asignarRol(usuarioSinAreas, "INVENTARIO");
		jdbc.update("UPDATE usuarios SET areas_ids = ARRAY[]::uuid[] WHERE id = ?", UUID.fromString(usuarioSinAreas));
		mvc.perform(get("/api/v1/existencias-inventario").with(user("inventario-sin-areas"))).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(0));
	}

	private JsonNode consultarExistencias(String ruta, RequestPostProcessor actor) throws Exception {
		return deserializar(mvc.perform(get(ruta).param("size", "200").with(actor)).andExpect(status().isOk()));
	}

	private static JsonNode saldoDe(JsonNode pagina, UUID articulo, String alcance) {
		return StreamSupport.stream(pagina.path("content").spliterator(), false)
				.filter(fila -> articulo.toString().equals(fila.path("articuloId").asText())
						&& alcance.equals(fila.path("alcance").asText()))
				.findFirst().orElseThrow();
	}

	@Test
	void controlaElLoteDesdeProduccionHastaSuDisposicionFisicaConHistorial() throws Exception {
		var caso = prepararCalidadLote("flujo", true);
		var usos = "\"RESERVA\",\"CONSUMO_PRODUCCION\"";
		String datos = datosBloqueoCalidad(caso, 30, UUID.randomUUID(), usos);
		var bloqueo = altaComo("bloqueos-lote", datos, caso.calidad());
		String id = bloqueo.path("id").asText();
		assertThat(altaComo("bloqueos-lote", datos, caso.calidad())).isEqualTo(bloqueo);
		assertThat(bloqueo.path("responsableId").asText()).isEqualTo(caso.calidadId());
		assertThat(bloqueo.path("bloqueadoEn").asText()).isNotBlank();
		enviarAlta("bloqueos-lote", datos.replace("\"cantidad\":30", "\"cantidad\":31"), caso.calidad())
				.andExpect(status().isConflict());
		comprobarSaldoCalidad(caso, 100, 30, 70);
		mvc.perform(get("/api/v1/existencias-inventario").param("loteId", caso.lote().toString()).param("uso", "SALIDA_GENERAL")
				.with(caso.inventario())).andExpect(status().isOk()).andExpect(jsonPath("$.content[0].disponibles").value(100));
		String vista = "/api/v1/operaciones-orden/{id}/disponibilidad-materiales";
		mvc.perform(get(vista, caso.operacion()).with(caso.produccion())).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].disponibles").value(70));
		mvc.perform(get(vista, caso.operacion()).with(caso.externo())).andExpect(status().isNotFound());
		enviarAlta("movimientos-inventario", salidaCalidad(caso, 71), caso.inventario()).andExpect(status().isConflict());
		enviarAlta("reservas-materiales", datosReservaCalidad(caso, 71), caso.inventario()).andExpect(status().isConflict());
		enviarAlta("disposiciones-lote", datosDisposicionCalidad(id, "LIBERACION", 10), caso.inventario())
				.andExpect(status().isForbidden());
		String liberar = datosDisposicionCalidad(id, "LIBERACION", 10);
		var liberada = altaComo("disposiciones-lote", liberar, caso.calidad());
		assertThat(altaComo("disposiciones-lote", liberar, caso.calidad())).isEqualTo(liberada);
		assertThat(liberada.path("responsableId").asText()).isEqualTo(caso.calidadId());
		assertThat(liberada.path("justificacion").asText()).isEqualTo("Decisión documentada");
		assertThat(liberada.path("decididaEn").asText()).isNotBlank();
		enviarAlta("disposiciones-lote", liberar.replace("\"cantidad\":10", "\"cantidad\":1"), caso.calidad())
				.andExpect(status().isConflict());
		comprobarSaldoCalidad(caso, 100, 20, 80);

		String reproceso = altaComo("disposiciones-lote", agregarCampo(datosDisposicionCalidad(id, "REPROCESO", 8),
				"operacionOrdenId", caso.operacion().toString()), caso.calidad()).path("id").asText();
		comprobarSaldoCalidad(caso, 100, 20, 80);
		enviarAlta("movimientos-inventario", salidaCalidad(caso, 81), caso.inventario()).andExpect(status().isConflict());
		enviarAlta("movimientos-inventario", agregarCampo(salidaCalidad(caso, 9), "reprocesoId", reproceso),
				caso.inventario()).andExpect(status().isConflict());
		enviarAlta("movimientos-inventario", agregarCampo(datosMovimiento("SALIDA", caso.articulo(), caso.almacen(),
				caso.lote(), 1, UUID.randomUUID()), "reprocesoId", reproceso), caso.inventario()).andExpect(status().isBadRequest());
		UUID otraOperacion = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO operaciones_orden (id, orden_id, operacion_producto_id)
				SELECT ?, orden_id, operacion_producto_id FROM operaciones_orden WHERE id = ?
				""", otraOperacion, caso.operacion());
		enviarAlta("movimientos-inventario", agregarCampo(salidaCalidad(caso, 1)
				.replace(caso.operacion().toString(), otraOperacion.toString()), "reprocesoId", reproceso), caso.inventario())
				.andExpect(status().isBadRequest());

		String descarte = altaComo("disposiciones-lote", datosDisposicionCalidad(id, "DESCARTE", 5), caso.calidad())
				.path("id").asText();
		comprobarSaldoCalidad(caso, 100, 20, 80);
		mvc.perform(get("/api/v1/existencias-inventario").param("loteId", caso.lote().toString()).param("uso", "SALIDA_GENERAL")
				.with(caso.inventario())).andExpect(status().isOk()).andExpect(jsonPath("$.content[0].disponibles").value(87));
		String comando = claveConfirmacionCalidad();
		enviarAlta("disposiciones-lote/" + descarte + "/confirmar", comando, caso.calidad()).andExpect(status().isForbidden());
		var salida = confirmarCalidad(descarte, comando, caso.inventario());
		assertThat(salida.path("estado").asText()).isEqualTo("EJECUTADA");
		assertThat(salida.path("movimientoId").asText()).isNotBlank();
		assertThat(confirmarCalidad(descarte, comando, caso.inventario())).isEqualTo(salida);
		enviarAlta("disposiciones-lote/" + descarte + "/confirmar", claveConfirmacionCalidad(), caso.inventario())
				.andExpect(status().isConflict());
		comprobarSaldoCalidad(caso, 95, 15, 80);

		String devolucion = altaComo("disposiciones-lote", datosDisposicionCalidad(id, "DEVOLUCION", 3), caso.calidad())
				.path("id").asText();
		String confirmarDevolucion = claveConfirmacionCalidad();
		jdbc.execute("""
				ALTER TABLE disposiciones_lote ADD CONSTRAINT prueba_rechaza_vinculo_hu18
				CHECK (id <> '%s'::uuid OR movimiento_id IS NULL) NOT VALID
				""".formatted(UUID.fromString(devolucion)));
		try {
			enviarAlta("disposiciones-lote/" + devolucion + "/confirmar", confirmarDevolucion, caso.inventario())
					.andExpect(status().isBadRequest());
			comprobarSaldoCalidad(caso, 95, 15, 80);
			mvc.perform(get("/api/v1/disposiciones-lote/{id}", devolucion).with(caso.inventario()))
					.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PENDIENTE_EJECUCION"));
		} finally {
			jdbc.execute("ALTER TABLE disposiciones_lote DROP CONSTRAINT prueba_rechaza_vinculo_hu18");
		}
		var salidaProveedor = confirmarCalidad(devolucion, confirmarDevolucion, caso.inventario());
		mvc.perform(get("/api/v1/movimientos-inventario/{id}", salidaProveedor.path("movimientoId").asText())
				.with(caso.inventario())).andExpect(status().isOk()).andExpect(jsonPath("$.tipo").value("SALIDA"));
		comprobarSaldoCalidad(caso, 92, 12, 80);

		var resultadoReproceso = altaComo("disposiciones-lote", agregarCampo(datosDisposicionCalidad(id, "LIBERACION", 3),
				"reprocesoOrigenId", reproceso), caso.calidad());
		assertThat(resultadoReproceso.path("reprocesoOrigenId").asText()).isEqualTo(reproceso);
		var consumo = altaComo("movimientos-inventario", agregarCampo(salidaCalidad(caso, 2), "reprocesoId", reproceso),
				caso.inventario());
		assertThat(consumo.path("reprocesoId").asText()).isEqualTo(reproceso);
		comprobarSaldoCalidad(caso, 90, 7, 83);
		mvc.perform(get(vista, caso.operacion()).with(caso.produccion())).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].disponibles").value(83));
		mvc.perform(get("/api/v1/disposiciones-lote/{id}", reproceso).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.disponibleReproceso").value(3));
		mvc.perform(get("/api/v1/disposiciones-lote").param("bloqueoId", id).with(caso.inventario()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(5));
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", id).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(4)).andExpect(jsonPath("$.cantidadRestringida").value(7));
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", id).with(caso.externo())).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/bloqueos-lote").with(caso.externo())).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get("/api/v1/disposiciones-lote/{id}", reproceso).with(caso.externo())).andExpect(status().isNotFound());
		mvc.perform(put("/api/v1/bloqueos-lote/{id}", id).with(caso.calidad()).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datos)).andExpect(status().isForbidden());
		mvc.perform(delete("/api/v1/disposiciones-lote/{id}", reproceso).with(caso.calidad()).with(csrf()))
				.andExpect(status().isForbidden());
	}

	@Test
	void distingueUnCruceVerificadoYUnLoteSinAreaEnCalidad() throws Exception {
		var caso = prepararCalidadLote("cruce", false);
		String reserva = altaComo("reservas-materiales", datosReservaCalidad(caso, 30), caso.inventario()).path("id").asText();
		String usos = "\"RESERVA\"";
		String sinCruce = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 20, UUID.randomUUID(), usos), caso.calidad())
				.path("id").asText();
		var desconocido = saldoCalidad(caso);
		assertThat(desconocido.path("estado").asText()).isEqualTo("NO_VERIFICADO");
		assertThat(desconocido.path("disponibles").isNull()).isTrue();
		assertThat(desconocido.path("minimoGarantizado").asInt()).isEqualTo(50);
		altaComo("disposiciones-lote", datosDisposicionCalidad(sinCruce, "LIBERACION", 20), caso.calidad());
		String conCruce = altaComo("bloqueos-lote", agregarCampo(datosBloqueoCalidad(caso, 20, UUID.randomUUID(), usos),
				"reservaId", reserva), caso.calidad()).path("id").asText();
		var confirmado = saldoCalidad(caso);
		assertThat(confirmado.path("estado").asText()).isEqualTo("VERIFICADO");
		assertThat(confirmado.path("reservadasBloqueadas").asInt()).isEqualTo(20);
		assertThat(confirmado.path("disponibles").asInt()).isEqualTo(70);
		enviarAlta("bloqueos-lote", agregarCampo(datosBloqueoCalidad(caso, 11, UUID.randomUUID(), usos), "reservaId", reserva),
				caso.calidad()).andExpect(status().isConflict());
		String pendiente = altaComo("disposiciones-lote", datosDisposicionCalidad(conCruce, "DESCARTE", 5), caso.calidad())
				.path("id").asText();
		enviarAlta("disposiciones-lote/" + pendiente + "/confirmar", claveConfirmacionCalidad(), caso.inventario())
				.andExpect(status().isConflict());
		mvc.perform(put("/api/v1/reservas-materiales/{id}", reserva).with(caso.inventario()).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datosReservaCalidad(caso, 25))).andExpect(status().isConflict());
		mvc.perform(put("/api/v1/reservas-materiales/{id}", reserva).with(caso.inventario()).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datosReservaCalidad(caso, 30).replace("ACTIVA", "LIBERADA")))
				.andExpect(status().isBadRequest());
		enviarAlta("reservas-materiales/" + reserva + "/liberacion", "{\"motivo\":\"Autorizar disposición\"}", caso.inventario())
				.andExpect(status().isOk());
		confirmarCalidad(pendiente, claveConfirmacionCalidad(), caso.inventario());
		comprobarSaldoCalidad(caso, 95, 15, 80);

		UUID sinArea = UUID.randomUUID();
		jdbc.update("INSERT INTO lotes (id, articulo_id) VALUES (?, ?)", sinArea, caso.articulo());
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", caso.articulo(), caso.almacen(), sinArea,
				10, UUID.randomUUID()), caso.inventario());
		UUID historico = UUID.randomUUID();
		jdbc.update("INSERT INTO bloqueos_lote (id, lote_id, cantidad, usos_restringidos) VALUES (?, ?, 4, 'LEGADO')",
				historico, sinArea);
		enviarAlta("bloqueos-lote", datosBloqueoCalidad(caso, 1, UUID.randomUUID(), usos)
				.replace(caso.lote().toString(), sinArea.toString()), caso.calidad()).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", historico).with(caso.calidad())).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/existencias-inventario").param("loteId", sinArea.toString()).param("uso", "SALIDA_GENERAL")
				.with(caso.inventario())).andExpect(status().isOk()).andExpect(jsonPath("$.content[0].bloqueoGlobalAplicable").value(4));
	}

	@Test
	void comparteElBloqueoDeArticuloEntreSalidasYDecisionesDeCalidad() throws Exception {
		var caso = prepararCalidadLote("carrera", false);
		String usos = "\"SALIDA_GENERAL\"";
		CyclicBarrier partida = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var bloquear = ejecutor.submit(() -> {
				partida.await(10, TimeUnit.SECONDS);
				return enviarAlta("bloqueos-lote", datosBloqueoCalidad(caso, 60, UUID.randomUUID(), usos), caso.calidad())
						.andReturn().getResponse().getStatus();
			});
			var sacar = ejecutor.submit(() -> {
				partida.await(10, TimeUnit.SECONDS);
				return enviarAlta("movimientos-inventario", datosMovimiento("SALIDA", caso.articulo(), caso.almacen(),
						caso.lote(), 60, UUID.randomUUID()), caso.inventario()).andReturn().getResponse().getStatus();
			});
			assertThat(new int[]{bloquear.get(15, TimeUnit.SECONDS), sacar.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(201, 409);
		}
		String id = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 30, UUID.randomUUID(), usos), caso.calidad())
				.path("id").asText();
		CyclicBarrier decidir = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<Integer> peticion = () -> {
				decidir.await(10, TimeUnit.SECONDS);
				return enviarAlta("disposiciones-lote", datosDisposicionCalidad(id, "LIBERACION", 20), caso.calidad())
						.andReturn().getResponse().getStatus();
			};
			var primera = ejecutor.submit(peticion);
			var segunda = ejecutor.submit(peticion);
			assertThat(new int[]{primera.get(15, TimeUnit.SECONDS), segunda.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(201, 409);
		}
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", id).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(10));
	}

	@Test
	void unaAutorizacionDeReprocesoFijaSuOrdenYOperacionDeCatalogo() throws Exception {
		var caso = prepararCalidadLote("destino-autorizado", false);
		UUID area = jdbc.queryForObject("SELECT area_id FROM ordenes_produccion WHERE id = ?", UUID.class, caso.orden());
		var supervisor = usuarioDeArea("supervision-destino-autorizado", area.toString(), "SUPERVISION_PRODUCCION");
		var destinos = prepararDestinosMismaArea(caso, area);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 10, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		String autorizacion = altaComo("disposiciones-lote", agregarCampo(datosDisposicionCalidad(bloqueo, "REPROCESO", 10),
				"operacionOrdenId", caso.operacion().toString()), caso.calidad()).path("id").asText();
		String cambio = """
				{"ordenId":"%s","operacionProductoId":"%s","secuencia":3,"estado":"PENDIENTE"}
				""";
		String ruta = "/api/v1/operaciones-orden/{id}";
		for (String datos : List.of(cambio.formatted(destinos.otraOrden(), destinos.catalogoActual()),
				cambio.formatted(caso.orden(), destinos.otroCatalogo()))) {
			mvc.perform(put(ruta, caso.operacion()).with(supervisor).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(datos)).andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value(containsString("autorización de reproceso")));
		}
		mvc.perform(put(ruta, caso.operacion()).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(cambio.formatted(caso.orden(), destinos.catalogoActual())))
				.andExpect(status().isOk()).andExpect(jsonPath("$.secuencia").value(3))
				.andExpect(jsonPath("$.ordenId").value(caso.orden().toString()));
		enviarAlta("movimientos-inventario", agregarCampo(salidaCalidad(caso, 10), "reprocesoId", autorizacion),
				caso.inventario()).andExpect(status().isCreated());
		mvc.perform(put(ruta, caso.operacion()).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(cambio.formatted(destinos.otraOrden(), destinos.catalogoActual())))
				.andExpect(status().isConflict());
	}

	@Test
	void unLoteProducidoConHistorialFijaSuOrdenDeOrigen() throws Exception {
		var caso = prepararCalidadLote("origen-con-historial", true);
		UUID area = jdbc.queryForObject("SELECT area_id FROM ordenes_produccion WHERE id = ?", UUID.class, caso.orden());
		var destinos = prepararDestinosMismaArea(caso, area);
		var supervisor = usuarioDeArea("supervision-origen-con-historial", area.toString(), "SUPERVISION_PRODUCCION");
		String recurso = "/api/v1/operaciones-orden/{id}";
		String cambio = """
				{"ordenId":"%s","operacionProductoId":"%s","secuencia":3,"estado":"PENDIENTE"}
				""".formatted(destinos.otraOrden(), destinos.catalogoActual());
		mvc.perform(put(recurso, caso.operacion()).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(cambio)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("lotes de origen con historial")));
		altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 20, UUID.randomUUID(), "\"RESERVA\""), caso.calidad());
		mvc.perform(put(recurso, caso.operacion()).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(cambio)).andExpect(status().isConflict());
		mvc.perform(get(recurso, caso.operacion()).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.ordenId").value(caso.orden().toString()));
		comprobarSaldoCalidad(caso, 100, 20, 80);

		UUID operacionSinHistorial = UUID.randomUUID();
		jdbc.update("INSERT INTO operaciones_orden (id, orden_id, operacion_producto_id) VALUES (?, ?, ?)",
				operacionSinHistorial, caso.orden(), destinos.catalogoActual());
		mvc.perform(put(recurso, operacionSinHistorial).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(cambio)).andExpect(status().isOk())
				.andExpect(jsonPath("$.ordenId").value(destinos.otraOrden().toString()));
	}

	private DestinosCalidad prepararDestinosMismaArea(LoteCalidadPrueba caso, UUID area) {
		UUID linea = UUID.randomUUID(), version = UUID.randomUUID(), otraOrden = UUID.randomUUID();
		UUID otroCatalogo = UUID.randomUUID();
		UUID catalogoActual = jdbc.queryForObject("SELECT operacion_producto_id FROM operaciones_orden WHERE id = ?",
				UUID.class, caso.operacion());
		jdbc.update("INSERT INTO lineas (id, area_id) VALUES (?, ?)", linea, area);
		jdbc.update("INSERT INTO versiones_producto (id) VALUES (?)", version);
		jdbc.update("UPDATE operaciones_producto SET version_id = ?, secuencia = 1 WHERE id = ?", version, catalogoActual);
		jdbc.update("UPDATE ordenes_produccion SET linea_id = ?, version_id = ? WHERE id = ?", linea, version, caso.orden());
		jdbc.update("INSERT INTO ordenes_produccion (id, area_id, linea_id, version_id, estado)"
				+ " VALUES (?, ?, ?, ?, 'EN_PRODUCCION')", otraOrden, area, linea, version);
		jdbc.update("INSERT INTO operaciones_producto (id, version_id, secuencia) VALUES (?, ?, 2)", otroCatalogo, version);
		return new DestinosCalidad(catalogoActual, otroCatalogo, otraOrden);
	}

	private record DestinosCalidad(UUID catalogoActual, UUID otroCatalogo, UUID otraOrden) {
	}

	@Test
	void inventarioAsignaLaPrimeraAreaDelLoteHistoricoConAuditoria() throws Exception {
		var caso = prepararCalidadLote("asignacion-area-legada", false);
		UUID lote = UUID.randomUUID();
		UUID area = jdbc.queryForObject("SELECT area_id FROM lotes WHERE id = ?", UUID.class, caso.lote());
		jdbc.update("""
				INSERT INTO lotes (id, articulo_id, codigo, fecha)
				VALUES (?, ?, 'LOTE-HISTORICO', DATE '2026-01-10')
				""", lote, caso.articulo());
		var entrada = altaComo("movimientos-inventario", datosMovimiento("ENTRADA", caso.articulo(), caso.almacen(),
				lote, 20, UUID.randomUUID()), caso.inventario());
		String datosBloqueo = datosBloqueoCalidad(caso, 5, UUID.randomUUID(), "\"RESERVA\"")
				.replace(caso.lote().toString(), lote.toString());
		enviarAlta("bloqueos-lote", datosBloqueo, caso.calidad()).andExpect(status().isNotFound());
		String ruta = "/api/v1/lotes/{id}";
		String asignacion = "{\"areaId\":\"%s\"}".formatted(area);
		mvc.perform(put(ruta, lote).with(caso.calidad()).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(asignacion)).andExpect(status().isForbidden());
		String areaAjena = altaArea("Área fuera de alcance para el lote histórico");
		mvc.perform(put(ruta, lote).with(caso.inventario()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(asignacion.replace(area.toString(), areaAjena))).andExpect(status().isForbidden());
		mvc.perform(put(ruta, lote).with(caso.inventario()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(agregarCampo(asignacion, "codigo", "OTRO-CODIGO"))).andExpect(status().isConflict());

		var asignado = deserializar(mvc.perform(put(ruta, lote).with(caso.inventario()).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(asignacion)).andExpect(status().isOk())
				.andExpect(jsonPath("$.areaId").value(area.toString()))
				.andExpect(jsonPath("$.articuloId").value(caso.articulo().toString()))
				.andExpect(jsonPath("$.codigo").value("LOTE-HISTORICO"))
				.andExpect(jsonPath("$.fecha").value("2026-01-10")));
		altaComo("bloqueos-lote", datosBloqueo, caso.calidad());
		assertThat(deserializar(mvc.perform(put(ruta, lote).with(caso.inventario()).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(asignacion)).andExpect(status().isOk()))).isEqualTo(asignado);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM auditoria_cambios WHERE entidad = 'lotes' AND registro_id = ?
				  AND accion = 'ASIGNAR_AREA' AND usuario_id = ? AND ocurrido_en IS NOT NULL
				  AND (valores_anteriores ->> 'areaId') IS NULL AND valores_nuevos ->> 'areaId' = ?
				""", Long.class, lote, UUID.fromString(entrada.path("responsableId").asText()), area.toString())).isEqualTo(1L);
	}

	@Test
	void conciliaDecisionesHistoricasConEvidenciaExistenteOSinSalidaFisica() throws Exception {
		var caso = prepararCalidadLote("conciliacion", false);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 30, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		String datosSalida = datosMovimiento("SALIDA", caso.articulo(), caso.almacen(), caso.lote(), 10, UUID.randomUUID());
		var salida = altaComo("movimientos-inventario", datosSalida, caso.inventario());
		String menor = altaComo("movimientos-inventario",
				datosMovimiento("SALIDA", caso.articulo(), caso.almacen(), caso.lote(), 5, UUID.randomUUID()),
				caso.inventario()).path("id").asText();
		UUID descarte = UUID.randomUUID(), devolucion = UUID.randomUUID(), reproceso = UUID.randomUUID();
		for (var fila : Map.of(descarte, "DESCARTE", devolucion, "DEVOLUCION", reproceso, " reproceso ").entrySet()) {
			jdbc.update("""
					INSERT INTO disposiciones_lote (id, bloqueo_id, cantidad, decision, justificacion, responsable_id, decidida_en)
					VALUES (?, ?, 10, ?, 'Motivo histórico', ?, CURRENT_TIMESTAMP)
					""", fila.getKey(), UUID.fromString(bloqueo), fila.getValue(), UUID.fromString(caso.calidadId()));
		}
		String ruta = "/api/v1/bloqueos-lote/{id}";
		mvc.perform(get(ruta, bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(0))
				.andExpect(jsonPath("$.pendienteEjecucion").value(0))
				.andExpect(jsonPath("$.pendienteConciliacion").value(30))
				.andExpect(jsonPath("$.cantidadRestringida").value(30));
		mvc.perform(get("/api/v1/disposiciones-lote/{id}", descarte).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PENDIENTE_CONCILIACION"));
		String recurso = "disposiciones-lote/" + descarte + "/conciliar";
		enviarAlta(recurso, agregarCampo(datosAjusteCalidad(), "movimientoId", menor), caso.inventario())
				.andExpect(status().isConflict());
		String conSalida = agregarCampo(datosAjusteCalidad(), "movimientoId", salida.path("id").asText());
		enviarAlta(recurso, conSalida, caso.calidad()).andExpect(status().isForbidden());
		var conciliada = deserializar(enviarAlta(recurso, conSalida, caso.inventario()).andExpect(status().isOk()));
		assertThat(conciliada.path("estado").asText()).isEqualTo("CONCILIADA_CON_SALIDA");
		assertThat(conciliada.path("justificacion").asText()).isEqualTo("Motivo histórico");
		assertThat(conciliada.path("movimientoId").asText()).isEqualTo(salida.path("id").asText());
		assertThat(conciliada.path("ajuste").path("registradaEn").asText()).isNotBlank();
		assertThat(deserializar(enviarAlta(recurso, conSalida, caso.inventario()).andExpect(status().isOk())))
				.isEqualTo(conciliada);
		assertThat(altaComo("movimientos-inventario", datosSalida, caso.inventario())).isEqualTo(salida);
		enviarAlta("disposiciones-lote/" + devolucion + "/conciliar", conSalida, caso.inventario())
				.andExpect(status().isConflict());

		for (UUID historica : List.of(devolucion, reproceso)) {
			String reapertura = "disposiciones-lote/" + historica + "/conciliar";
			String sinSalida = datosAjusteCalidad();
			enviarAlta(reapertura, sinSalida, caso.inventario()).andExpect(status().isForbidden());
			enviarAlta(reapertura, sinSalida, caso.calidad()).andExpect(status().isOk())
					.andExpect(jsonPath("$.estado").value("CONCILIADA_SIN_SALIDA"))
					.andExpect(jsonPath("$.ajuste.responsableId").value(caso.calidadId()));
		}
		var historial = deserializar(mvc.perform(get("/api/v1/disposiciones-lote")
				.param("bloqueoId", bloqueo).with(caso.inventario())).andExpect(status().isOk())).path("content");
		var disposicionesPorId = StreamSupport.stream(historial.spliterator(), false)
				.collect(Collectors.toMap(d -> d.path("id").asText(), d -> d));
		assertThat(disposicionesPorId.get(descarte.toString())).isEqualTo(conciliada);
		assertThat(disposicionesPorId.get(devolucion.toString()).path("ajuste").path("tipo").asText())
				.isEqualTo("CONCILIACION_SIN_SALIDA");
		mvc.perform(get(ruta, bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(20))
				.andExpect(jsonPath("$.pendienteConciliacion").value(0))
				.andExpect(jsonPath("$.cantidadRestringida").value(20));
		comprobarSaldoCalidad(caso, 85, 20, 65);
		altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "LIBERACION", 20), caso.calidad());
		comprobarSaldoCalidad(caso, 85, 0, 85);
	}

	@Test
	void conciliaUnDescarteSinAlmacenConUnaSalidaQueLoIdentifica() throws Exception {
		var caso = prepararCalidadLote("conciliacion-almacen-acreditado", false);
		UUID bloqueo = UUID.randomUUID(), descarte = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO bloqueos_lote (id, lote_id, cantidad, usos_restringidos, bloqueado_en)
				VALUES (?, ?, 10, 'RESERVA', CURRENT_TIMESTAMP)
				""", bloqueo, caso.lote());
		var salida = altaComo("movimientos-inventario", datosMovimiento("SALIDA", caso.articulo(), caso.almacen(),
				caso.lote(), 10, UUID.randomUUID()), caso.inventario());
		jdbc.update("""
				INSERT INTO disposiciones_lote (id, bloqueo_id, cantidad, decision, justificacion)
				VALUES (?, ?, 10, 'DESCARTE', 'Descarte documentado')
				""", descarte, bloqueo);
		UUID sinAlmacen = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO movimientos_inventario (id, articulo_id, lote_id, tipo, cantidad, registrado_en)
				VALUES (?, ?, ?, 'SALIDA', 10, CURRENT_TIMESTAMP)
				""", sinAlmacen, caso.articulo(), caso.lote());
		String ruta = "disposiciones-lote/" + descarte + "/conciliar";
		enviarAlta(ruta, agregarCampo(datosAjusteCalidad(), "movimientoId", sinAlmacen.toString()), caso.inventario())
				.andExpect(status().isConflict());
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteConciliacion").value(10));

		String vinculo = agregarCampo(datosAjusteCalidad(), "movimientoId", salida.path("id").asText());
		var conciliada = deserializar(enviarAlta(ruta, vinculo, caso.inventario()).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("CONCILIADA_CON_SALIDA"))
				.andExpect(jsonPath("$.movimientoId").value(salida.path("id").asText()))
				.andExpect(jsonPath("$.ajuste.responsableId").value(salida.path("responsableId").asText())));
		assertThat(deserializar(enviarAlta(ruta, vinculo, caso.inventario()).andExpect(status().isOk()))).isEqualTo(conciliada);
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.almacenId").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.pendienteConciliacion").value(0))
				.andExpect(jsonPath("$.cantidadRestringida").value(0));
		var saldo = saldoCalidad(caso);
		assertThat(saldo.path("existentes").asInt()).isEqualTo(90);
		assertThat(saldo.path("bloqueoGlobalAplicable").asInt()).isZero();
		assertThat(saldo.path("disponibles").asInt()).isEqualTo(90);
	}

	@Test
	void calidadRechazaMotivosYJustificacionesSinContenidoVisible() throws Exception {
		var caso = prepararCalidadLote("textos-invisibles", false);
		String datosBloqueo = datosBloqueoCalidad(caso, 30, UUID.randomUUID(), "\"RESERVA\"");
		List<String> invisibles = List.of("   ", "\t\n\u00A0\u202F", "\u200B\u200D\u2060\uFEFF", "\u034F\uFE0F", "\u115F\u2800\uFFA0");
		for (String invisible : invisibles) {
			var datos = (ObjectNode) jsonMapper.readTree(datosBloqueo);
			enviarAlta("bloqueos-lote", datos.put("motivo", invisible).toString(), caso.calidad())
					.andExpect(status().isBadRequest());
		}
		String bloqueo = altaComo("bloqueos-lote", datosBloqueo, caso.calidad()).path("id").asText();
		String datosLiberacion = datosDisposicionCalidad(bloqueo, "LIBERACION", 5);
		for (String invisible : invisibles) {
			var datos = (ObjectNode) jsonMapper.readTree(datosLiberacion);
			enviarAlta("disposiciones-lote", datos.put("justificacion", invisible).toString(), caso.calidad())
					.andExpect(status().isBadRequest());
		}
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(30));
		var datosValidos = (ObjectNode) jsonMapper.readTree(datosLiberacion);
		altaComo("disposiciones-lote", datosValidos.put("justificacion", "Inspección aprobada 👩‍🔧").toString(), caso.calidad());

		String descarte = altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "DESCARTE", 5), caso.calidad())
				.path("id").asText();
		UUID historica = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO disposiciones_lote (id, bloqueo_id, cantidad, decision) VALUES (?, ?, 5, 'DESCARTE')
				""", historica, UUID.fromString(bloqueo));
		var ajuste = (ObjectNode) jsonMapper.readTree(datosAjusteCalidad());
		ajuste.put("justificacion", "\u200B\u2060");
		enviarAlta("disposiciones-lote/" + descarte + "/anular", ajuste.toString(), caso.calidad())
				.andExpect(status().isBadRequest());
		enviarAlta("disposiciones-lote/" + historica + "/conciliar", ajuste.toString(), caso.calidad())
				.andExpect(status().isBadRequest());
	}

	@Test
	void actualizaMainDesdeV34YConservaLasDecisionesHistoricasDeV28() {
		String esquema = "disposicion_calidad_test";
		var migraciones = Flyway.configure().dataSource(dataSource).schemas(esquema).defaultSchema(esquema)
				.locations("classpath:db/migration");
		migraciones.target(MigrationVersion.fromVersion("28")).load().migrate();
		UUID lote = UUID.randomUUID(), articulo = UUID.randomUUID(), bloqueo = UUID.randomUUID(), descarte = UUID.randomUUID();
		UUID bloqueoSinTipo = UUID.randomUUID(), decisionSinTipo = UUID.randomUUID();
		jdbc.update("INSERT INTO disposicion_calidad_test.articulos (id) VALUES (?)", articulo);
		jdbc.update("INSERT INTO disposicion_calidad_test.lotes (id, articulo_id) VALUES (?, ?)", lote, articulo);
		jdbc.update("INSERT INTO disposicion_calidad_test.bloqueos_lote (id, lote_id, cantidad) VALUES (?, ?, 10)", bloqueo, lote);
		jdbc.update("INSERT INTO disposicion_calidad_test.bloqueos_lote (id, lote_id, cantidad) VALUES (?, ?, 30)", bloqueoSinTipo, lote);
		jdbc.update("""
				INSERT INTO disposicion_calidad_test.disposiciones_lote (id, bloqueo_id, cantidad, decision, justificacion)
				VALUES (?, ?, 10, 'DESCARTE', 'Antes de la migración')
				""", descarte, bloqueo);
		jdbc.update("""
				INSERT INTO disposicion_calidad_test.disposiciones_lote (id, bloqueo_id, cantidad, justificacion)
				VALUES (?, ?, 30, 'Tipo sin registrar antes de migrar')
				""", decisionSinTipo, bloqueoSinTipo);
		migraciones.target(MigrationVersion.fromVersion("34")).load().migrate();
		var calidad = migraciones.target(MigrationVersion.fromVersion("37")).load();
		assertThat(calidad.info().current().getVersion()).isEqualTo(MigrationVersion.fromVersion("34"));
		assertThat(calidad.info().pending()).extracting(m -> m.getVersion().getVersion())
				.containsExactly("35", "36", "37");
		assertThat(calidad.migrate().migrationsExecuted).isEqualTo(3);
		calidad.validate();
		assertThat(jdbc.queryForObject("""
				SELECT b.pendiente_conciliacion = 10 AND b.pendiente_ejecucion = 0 AND b.pendiente = 0 AND b.vigente = 10
				    AND d.decision = 'DESCARTE' AND d.justificacion = 'Antes de la migración' AND d.movimiento_id IS NULL
				FROM disposicion_calidad_test.saldos_bloqueo_lote b
				JOIN disposicion_calidad_test.disposiciones_lote d ON d.bloqueo_id = b.id
				WHERE b.id = ? AND d.id = ?
				""", Boolean.class, bloqueo, descarte)).isTrue();
		assertThat(jdbc.queryForObject("""
				SELECT b.pendiente_conciliacion = 30 AND b.pendiente = 0 AND b.vigente = 30
				    AND d.decision IS NULL AND d.justificacion = 'Tipo sin registrar antes de migrar'
				FROM disposicion_calidad_test.saldos_bloqueo_lote b
				JOIN disposicion_calidad_test.disposiciones_lote d ON d.bloqueo_id = b.id
				WHERE b.id = ? AND d.id = ?
				""", Boolean.class, bloqueoSinTipo, decisionSinTipo)).isTrue();

		var proteccion = migraciones.target(MigrationVersion.fromVersion("38")).load();
		assertThat(proteccion.info().current().getVersion()).isEqualTo(MigrationVersion.fromVersion("37"));
		assertThat(proteccion.migrate().migrationsExecuted).isEqualTo(1);
		proteccion.validate();
		assertThat(jdbc.queryForObject("""
				SELECT cantidad_asignada = 30 AND pendiente_conciliacion = 30 AND vigente = 30
				FROM disposicion_calidad_test.saldos_bloqueo_lote WHERE id = ?
				""", Boolean.class, bloqueoSinTipo)).isTrue();
	}

	@Test
	void elReprocesoHistoricoRestringeLaSalidaGeneralHastaConciliarlo() throws Exception {
		var caso = prepararCalidadLote("reproceso-historico-protegido", false);
		UUID bloqueo = UUID.randomUUID(), reproceso = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO bloqueos_lote (id, lote_id, almacen_id, cantidad, usos_restringidos)
				VALUES (?, ?, ?, 20, 'RESERVA')
				""", bloqueo, caso.lote(), caso.almacen());
		jdbc.update("""
				INSERT INTO disposiciones_lote (id, bloqueo_id, decision, cantidad, justificacion)
				VALUES (?, ?, 'REPROCESO', 10, 'Resultado anterior a la migración')
				""", reproceso, bloqueo);

		String rutaSaldo = "/api/v1/existencias-inventario";
		mvc.perform(get(rutaSaldo).param("loteId", caso.lote().toString()).param("uso", "SALIDA_GENERAL")
				.with(caso.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].existentes").value(100))
				.andExpect(jsonPath("$.content[0].disponibles").value(90));
		enviarAlta("movimientos-inventario", datosMovimiento("SALIDA", caso.articulo(), caso.almacen(), caso.lote(),
				100, UUID.randomUUID()), caso.inventario()).andExpect(status().isConflict());
		altaComo("movimientos-inventario", datosMovimiento("SALIDA", caso.articulo(), caso.almacen(), caso.lote(),
				90, UUID.randomUUID()), caso.inventario());
		mvc.perform(get(rutaSaldo).param("loteId", caso.lote().toString()).param("uso", "SALIDA_GENERAL")
				.with(caso.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].existentes").value(10))
				.andExpect(jsonPath("$.content[0].disponibles").value(0));
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteConciliacion").value(10))
				.andExpect(jsonPath("$.asignadaReproceso").value(0));
		String nuevoReproceso = agregarCampo(datosDisposicionCalidad(bloqueo.toString(), "REPROCESO", 10),
				"operacionOrdenId", caso.operacion().toString());
		enviarAlta("disposiciones-lote", nuevoReproceso, caso.calidad()).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("saldo físico")));

		enviarAlta("disposiciones-lote/" + reproceso + "/conciliar", datosAjusteCalidad(), caso.calidad())
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CONCILIADA_SIN_SALIDA"));
		mvc.perform(get(rutaSaldo).param("loteId", caso.lote().toString()).param("uso", "SALIDA_GENERAL")
				.with(caso.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].disponibles").value(10));
		comprobarSaldoCalidad(caso, 10, 20, 0);
	}

	@Test
	void conciliaYLuegoLiberaUnBloqueoConDecisionHistoricaSinTipo() throws Exception {
		var caso = prepararCalidadLote("historica-sin-tipo", false);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 30, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		UUID decision = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO disposiciones_lote (id, bloqueo_id, cantidad, justificacion)
				VALUES (?, ?, 30, 'Decisión original sin tipo')
				""", decision, UUID.fromString(bloqueo));
		String ruta = "/api/v1/bloqueos-lote/{id}";
		mvc.perform(get(ruta, bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(0))
				.andExpect(jsonPath("$.pendienteConciliacion").value(30))
				.andExpect(jsonPath("$.cantidadRestringida").value(30));
		mvc.perform(get("/api/v1/disposiciones-lote/{id}", decision).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PENDIENTE_CONCILIACION"));
		enviarAlta("disposiciones-lote/" + decision + "/conciliar", datosAjusteCalidad(), caso.calidad())
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CONCILIADA_SIN_SALIDA"))
				.andExpect(jsonPath("$.decision").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.justificacion").value("Decisión original sin tipo"));
		mvc.perform(get(ruta, bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(30))
				.andExpect(jsonPath("$.pendienteConciliacion").value(0));
		altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "LIBERACION", 30), caso.calidad());
		comprobarSaldoCalidad(caso, 100, 0, 100);
	}

	@Test
	void autorizaReprocesoSoloParaLaRecetaYElSaldoFisicoDelLote() throws Exception {
		var caso = prepararCalidadLote("reproceso-ejecutable", false);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 30, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		String autorizacionCompleta = agregarCampo(datosDisposicionCalidad(bloqueo, "REPROCESO", 30),
				"operacionOrdenId", caso.operacion().toString());
		jdbc.update("DELETE FROM materiales_requeridos WHERE articulo_id = ?", caso.articulo());
		enviarAlta("disposiciones-lote", autorizacionCompleta, caso.calidad()).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value(containsString("materiales requeridos")));
		jdbc.update("""
				INSERT INTO materiales_requeridos (id, operacion_id, articulo_id, cantidad_por_unidad)
				SELECT ?, operacion_producto_id, ?, 1 FROM operaciones_orden WHERE id = ?
				""", UUID.randomUUID(), caso.articulo(), caso.operacion());
		altaComo("movimientos-inventario", datosMovimiento("SALIDA", caso.articulo(), caso.almacen(),
				caso.lote(), 100, UUID.randomUUID()), caso.inventario());
		enviarAlta("disposiciones-lote", autorizacionCompleta, caso.calidad()).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("saldo físico")));
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(30)).andExpect(jsonPath("$.asignadaReproceso").value(0));

		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", caso.articulo(), caso.almacen(),
				caso.lote(), 20, UUID.randomUUID()), caso.inventario());
		String parcial = agregarCampo(datosDisposicionCalidad(bloqueo, "REPROCESO", 20),
				"operacionOrdenId", caso.operacion().toString());
		var autorizada = altaComo("disposiciones-lote", parcial, caso.calidad());
		assertThat(autorizada.path("disponibleReproceso").asInt()).isEqualTo(20);
		String adicional = agregarCampo(datosDisposicionCalidad(bloqueo, "REPROCESO", 1),
				"operacionOrdenId", caso.operacion().toString());
		enviarAlta("disposiciones-lote", adicional, caso.calidad()).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("saldo físico")));
		String reproceso = autorizada.path("id").asText();
		var descarte = altaComo("disposiciones-lote",
				agregarCampo(datosDisposicionCalidad(bloqueo, "DESCARTE", 5), "reprocesoOrigenId", reproceso), caso.calidad());
		altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "LIBERACION", 10), caso.calidad());
		confirmarCalidad(descarte.path("id").asText(), claveConfirmacionCalidad(), caso.inventario());
		enviarAlta("movimientos-inventario", agregarCampo(salidaCalidad(caso, 15), "reprocesoId", reproceso),
				caso.inventario()).andExpect(status().isCreated());
	}

	@Test
	void elDetalleYElListadoConservanLasDisposicionesConCantidadNoFinita() throws Exception {
		var caso = prepararCalidadLote("disposicion-cantidad-no-finita", false);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 30, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		var liberacion = altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "LIBERACION", 10), caso.calidad());
		for (String cantidad : List.of("NaN", "Infinity", "-Infinity")) {
			UUID id = UUID.randomUUID();
			jdbc.update("""
					INSERT INTO disposiciones_lote (id, bloqueo_id, decision, cantidad, justificacion)
					VALUES (?, ?, 'DESCARTE', cast(? AS numeric), 'Documento histórico')
					""", id, UUID.fromString(bloqueo), cantidad);
			var detalle = deserializar(mvc.perform(get("/api/v1/disposiciones-lote/{id}", id).with(caso.calidad()))
					.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("NO_VERIFICADA")));
			assertThat(detalle.path("cantidad").isNull()).isTrue();
			assertThat(detalle.path("cantidadNoFinita").asText()).isEqualTo(cantidad);
			assertThat(detalle.path("decision").asText()).isEqualTo("DESCARTE");
			assertThat(detalle.path("justificacion").asText()).isEqualTo("Documento histórico");
		}
		var listado = deserializar(mvc.perform(get("/api/v1/disposiciones-lote").param("bloqueoId", bloqueo)
				.with(caso.inventario())).andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(4)));
		assertThat(StreamSupport.stream(listado.path("content").spliterator(), false).toList()).contains(liberacion);
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(20))
				.andExpect(jsonPath("$.pendienteConciliacion").value(0))
				.andExpect(jsonPath("$.cantidadRestringida").value(20));
	}

	@Test
	void unaOrdenFueraDeProduccionNoAdmiteUnaAutorizacionNuevaDeReproceso() throws Exception {
		var caso = prepararCalidadLote("reproceso-orden-cerrada", false);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 30, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		String autorizacion = agregarCampo(datosDisposicionCalidad(bloqueo, "REPROCESO", 10),
				"operacionOrdenId", caso.operacion().toString());
		for (String estado : List.of("CERRADA", "CANCELADA", "FINALIZADA", "PAUSADA", "PROGRAMADA")) {
			jdbc.update("UPDATE ordenes_produccion SET estado = ? WHERE id = ?", estado, caso.orden());
			enviarAlta("disposiciones-lote", autorizacion, caso.calidad()).andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value(containsString("debe estar en producción")));
		}
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(30)).andExpect(jsonPath("$.asignadaReproceso").value(0));
		mvc.perform(get("/api/v1/disposiciones-lote").param("bloqueoId", bloqueo).with(caso.calidad()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
		jdbc.update("UPDATE ordenes_produccion SET estado = 'EN_PRODUCCION' WHERE id = ?", caso.orden());
		var concedida = altaComo("disposiciones-lote", autorizacion, caso.calidad());
		jdbc.update("UPDATE ordenes_produccion SET estado = 'CERRADA' WHERE id = ?", caso.orden());
		assertThat(altaComo("disposiciones-lote", autorizacion, caso.calidad())).isEqualTo(concedida);
	}

	@Test
	void unArticuloInactivoNoAdmiteUnaAutorizacionNuevaDeReproceso() throws Exception {
		var caso = prepararCalidadLote("reproceso-articulo-inactivo", false);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 30, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		String articulo = """
				{"codigo":"%s","nombre":"Material de reproceso","categoria":"INSUMO","unidad":"ud",
				 "requiereLote":true,"activo":%s}
				""";
		String rutaArticulo = "/api/v1/articulos/{id}";
		mvc.perform(put(rutaArticulo, caso.articulo()).with(caso.inventario()).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(articulo.formatted(caso.articulo(), false)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(false));
		String autorizacion = agregarCampo(datosDisposicionCalidad(bloqueo, "REPROCESO", 10),
				"operacionOrdenId", caso.operacion().toString());
		enviarAlta("disposiciones-lote", autorizacion, caso.calidad()).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("artículo debe estar activo")));
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(30)).andExpect(jsonPath("$.asignadaReproceso").value(0));
		mvc.perform(get("/api/v1/disposiciones-lote").param("bloqueoId", bloqueo).with(caso.calidad()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));

		mvc.perform(put(rutaArticulo, caso.articulo()).with(caso.inventario()).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(articulo.formatted(caso.articulo(), true)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(true));
		String reproceso = altaComo("disposiciones-lote", autorizacion, caso.calidad()).path("id").asText();
		enviarAlta("movimientos-inventario", agregarCampo(salidaCalidad(caso, 10), "reprocesoId", reproceso),
				caso.inventario()).andExpect(status().isCreated());
	}

	@Test
	void unAlmacenInactivoNoAdmiteDisposicionesQueComprometenStock() throws Exception {
		var caso = prepararCalidadLote("reproceso-almacen-inactivo", false);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 30, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		jdbc.update("UPDATE almacenes SET activo = false WHERE id = ?", caso.almacen());
		String autorizacion = agregarCampo(datosDisposicionCalidad(bloqueo, "REPROCESO", 10),
				"operacionOrdenId", caso.operacion().toString());
		for (String datos : List.of(autorizacion, datosDisposicionCalidad(bloqueo, "DESCARTE", 5),
				datosDisposicionCalidad(bloqueo, "DEVOLUCION", 5))) {
			enviarAlta("disposiciones-lote", datos, caso.calidad()).andExpect(status().isConflict())
					.andExpect(jsonPath("$.detail").value(containsString("almacén debe estar activo")));
		}
		mvc.perform(get("/api/v1/bloqueos-lote/{id}", bloqueo).with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.pendienteDecision").value(30))
				.andExpect(jsonPath("$.asignadaReproceso").value(0))
				.andExpect(jsonPath("$.pendienteEjecucion").value(0));
		mvc.perform(get("/api/v1/disposiciones-lote").param("bloqueoId", bloqueo).with(caso.calidad()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
		altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "LIBERACION", 5), caso.calidad());

		jdbc.update("UPDATE almacenes SET activo = true WHERE id = ?", caso.almacen());
		String reproceso = altaComo("disposiciones-lote", autorizacion, caso.calidad()).path("id").asText();
		enviarAlta("movimientos-inventario", agregarCampo(salidaCalidad(caso, 10), "reprocesoId", reproceso),
				caso.inventario()).andExpect(status().isCreated());
	}

	@Test
	void laRecetaConservaElMaterialMientrasUnReprocesoPuedaConsumirlo() throws Exception {
		var caso = prepararCalidadLote("receta-de-reproceso", false);
		UUID area = jdbc.queryForObject("SELECT area_id FROM lotes WHERE id = ?", UUID.class, caso.lote());
		var supervisor = usuarioDeArea("supervision-receta-de-reproceso", area.toString(), "SUPERVISION_PRODUCCION");
		UUID catalogo = jdbc.queryForObject("SELECT operacion_producto_id FROM operaciones_orden WHERE id = ?",
				UUID.class, caso.operacion());
		UUID material = jdbc.queryForObject("SELECT id FROM materiales_requeridos WHERE articulo_id = ?",
				UUID.class, caso.articulo());
		UUID otroArticulo = UUID.randomUUID(), otraOperacion = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, unidad, activo) VALUES (?, 'ud', true)", otroArticulo);
		jdbc.update("INSERT INTO operaciones_producto (id) VALUES (?)", otraOperacion);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 20, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		String reproceso = altaComo("disposiciones-lote",
				agregarCampo(datosDisposicionCalidad(bloqueo, "REPROCESO", 10), "operacionOrdenId", caso.operacion().toString()),
				caso.calidad()).path("id").asText();
		String ruta = "/api/v1/materiales-requeridos/{id}";
		String receta = """
				{"operacionId":"%s","articuloId":"%s","cantidadPorUnidad":2}
				""";
		mvc.perform(put(ruta, material).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(receta.formatted(catalogo, caso.articulo())))
				.andExpect(status().isOk()).andExpect(jsonPath("$.cantidadPorUnidad").value(2));
		String duplicado = altaComo("materiales-requeridos", receta.formatted(catalogo, caso.articulo()), supervisor)
				.path("id").asText();
		mvc.perform(delete(ruta, duplicado).with(supervisor).with(csrf())).andExpect(status().isNoContent());
		for (String cambio : List.of(receta.formatted(catalogo, otroArticulo), receta.formatted(otraOperacion, caso.articulo()))) {
			mvc.perform(put(ruta, material).with(supervisor).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(cambio)).andExpect(status().isConflict());
		}
		mvc.perform(delete(ruta, material).with(supervisor).with(csrf())).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("reproceso autorizado")));
		var salida = altaComo("movimientos-inventario", agregarCampo(salidaCalidad(caso, 10), "reprocesoId", reproceso),
				caso.inventario());
		mvc.perform(delete(ruta, material).with(supervisor).with(csrf())).andExpect(status().isConflict());
		String devolver = datosMovimiento("DEVOLUCION", caso.articulo(), caso.almacen(), caso.lote(), 10, UUID.randomUUID());
		altaComo("movimientos-inventario", agregarCampo(devolver, "movimientoOrigenId", salida.path("id").asText()), caso.inventario());
		altaComo("disposiciones-lote", agregarCampo(datosDisposicionCalidad(bloqueo, "LIBERACION", 10),
				"reprocesoOrigenId", reproceso), caso.calidad());
		mvc.perform(delete(ruta, material).with(supervisor).with(csrf())).andExpect(status().isNoContent());
	}

	@Test
	void consultaLosBloqueosHistoricosConCantidadesNoFinitas() throws Exception {
		var caso = prepararCalidadLote("bloqueo-cantidad-no-finita", false);
		for (String cantidad : List.of("NaN", "Infinity", "-Infinity", "-1")) {
			UUID bloqueo = UUID.randomUUID();
			jdbc.update("""
					INSERT INTO bloqueos_lote (id, lote_id, almacen_id, cantidad, motivo)
					VALUES (?, ?, ?, cast(? AS numeric), 'Cantidad histórica')
					""", bloqueo, caso.lote(), caso.almacen(), cantidad);
			var detalle = deserializar(mvc.perform(get("/api/v1/bloqueos-lote/{id}", bloqueo).with(caso.calidad()))
					.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("NO_VERIFICADO")));
			assertThat(detalle.path("cantidadRestringida").isNull()).isTrue();
			if ("-1".equals(cantidad)) {
				assertThat(detalle.path("cantidad").asInt()).isEqualTo(-1);
				assertThat(detalle.path("cantidadNoFinita").isNull()).isTrue();
			} else {
				assertThat(detalle.path("cantidad").isNull()).isTrue();
				assertThat(detalle.path("cantidadNoFinita").asText()).isEqualTo(cantidad);
			}
		}
		mvc.perform(get("/api/v1/bloqueos-lote").with(caso.calidad())).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(4));
	}

	@Test
	void exigeSaldoFisicoParaDecidirYPermiteAnularUnaSalidaPendiente() throws Exception {
		var caso = prepararCalidadLote("anulacion", false);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 30, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		altaComo("movimientos-inventario", datosMovimiento("SALIDA", caso.articulo(), caso.almacen(),
				caso.lote(), 100, UUID.randomUUID()), caso.inventario());
		enviarAlta("disposiciones-lote", datosDisposicionCalidad(bloqueo, "DESCARTE", 30), caso.calidad())
				.andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(containsString("saldo físico")));
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", caso.articulo(), caso.almacen(),
				caso.lote(), 25, UUID.randomUUID()), caso.inventario());
		String descarte = altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "DESCARTE", 25), caso.calidad())
				.path("id").asText();
		enviarAlta("disposiciones-lote", datosDisposicionCalidad(bloqueo, "DEVOLUCION", 5), caso.calidad())
				.andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(containsString("saldo físico")));
		// Simula un movimiento histórico fuera del flujo actual de inventario.
		jdbc.update("""
				INSERT INTO movimientos_inventario (id, articulo_id, almacen_id, lote_id, tipo, cantidad)
				VALUES (?, ?, ?, ?, 'SALIDA', 25)
				""", UUID.randomUUID(), caso.articulo(), caso.almacen(), caso.lote());
		String recurso = "disposiciones-lote/" + descarte;
		enviarAlta(recurso + "/confirmar", claveConfirmacionCalidad(), caso.inventario()).andExpect(status().isConflict());
		String ajuste = datosAjusteCalidad();
		enviarAlta(recurso + "/anular", ajuste, caso.inventario()).andExpect(status().isForbidden());
		var anulada = deserializar(enviarAlta(recurso + "/anular", ajuste, caso.calidad()).andExpect(status().isOk()));
		assertThat(anulada.path("estado").asText()).isEqualTo("ANULADA");
		assertThat(anulada.path("justificacion").asText()).isEqualTo("Decisión documentada");
		assertThat(anulada.path("ajuste").path("responsableId").asText()).isEqualTo(caso.calidadId());
		assertThat(anulada.path("ajuste").path("justificacion").asText()).isEqualTo("Verificación física documentada");
		assertThat(anulada.path("movimientoId").isNull()).isTrue();
		assertThat(deserializar(enviarAlta(recurso + "/anular", ajuste, caso.calidad()).andExpect(status().isOk())))
				.isEqualTo(anulada);
		enviarAlta(recurso + "/anular", datosAjusteCalidad(), caso.calidad()).andExpect(status().isConflict());
		enviarAlta(recurso + "/confirmar", claveConfirmacionCalidad(), caso.inventario()).andExpect(status().isConflict());
		altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "LIBERACION", 30), caso.calidad());
		comprobarSaldoCalidad(caso, 0, 0, 0);
	}

	@Test
	void verificaSaldosPorLoteCuandoLaReservaYElBloqueoEstanSeparados() throws Exception {
		var caso = prepararCalidadLote("cruce-lotes-distintos", false);
		UUID loteB = UUID.randomUUID();
		jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) SELECT ?, articulo_id, area_id FROM lotes WHERE id = ?",
				loteB, caso.lote());
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", caso.articulo(), caso.almacen(),
				loteB, 100, UUID.randomUUID()), caso.inventario());
		altaComo("reservas-materiales", datosReservaCalidad(caso, 30), caso.inventario());
		altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 20, UUID.randomUUID(), "\"RESERVA\"")
				.replace(caso.lote().toString(), loteB.toString()), caso.calidad());
		comprobarSaldoCalidad(caso, 100, 0, 70);
		String ruta = "/api/v1/existencias-inventario";
		mvc.perform(get(ruta).param("loteId", loteB.toString()).with(caso.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].estado").value("VERIFICADO"))
				.andExpect(jsonPath("$.content[0].disponibles").value(80))
				.andExpect(jsonPath("$.content[0].reservadasBloqueadas").value(0));
		jdbc.update("UPDATE reservas_materiales SET lote_id = NULL WHERE lote_id = ?", caso.lote());
		mvc.perform(get(ruta).param("loteId", loteB.toString()).with(caso.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].estado").value("NO_VERIFICADO"))
				.andExpect(jsonPath("$.content[0].minimoGarantizado").value(80));
	}

	private static String datosAjusteCalidad() {
		return """
				{"justificacion":"Verificación física documentada","claveOperacion":"%s"}
				""".formatted(UUID.randomUUID());
	}

	private LoteCalidadPrueba prepararCalidadLote(String caso, boolean producido) throws Exception {
		return prepararCalidadLote(caso, producido, 100);
	}

	private LoteCalidadPrueba prepararCalidadLote(String caso, boolean producido, int inicial) throws Exception {
		String area = altaArea("Calidad de lotes " + caso);
		var inventario = usuarioDeArea("inventario-calidad-" + caso, area, "INVENTARIO");
		var produccion = usuarioDeArea("produccion-calidad-" + caso, area, "OPERACION");
		String cuentaExterna = altaUsuario("area-ajena-calidad-" + caso, altaArea("Área ajena de lotes " + caso), true);
		asignarRol(cuentaExterna, "CALIDAD");
		asignarRol(cuentaExterna, "OPERACION");
		var externo = user("area-ajena-calidad-" + caso);
		String calidadId = altaUsuario("calidad-lote-" + caso, area, true);
		asignarRol(calidadId, "CALIDAD");
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID(), orden = UUID.randomUUID();
		UUID operacion = UUID.randomUUID(), operacionProducto = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, unidad, requiere_lote, activo) VALUES (?, 'ud', true, true)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO ordenes_produccion (id, area_id, estado, cantidad_objetivo) VALUES (?, ?, 'EN_PRODUCCION', 100)", orden, UUID.fromString(area));
		jdbc.update("INSERT INTO operaciones_producto (id, nombre) VALUES (?, 'Operación de prueba')", operacionProducto);
		jdbc.update("INSERT INTO operaciones_orden (id, orden_id, operacion_producto_id) VALUES (?, ?, ?)", operacion, orden,
				operacionProducto);
		jdbc.update("INSERT INTO materiales_requeridos (id, operacion_id, articulo_id, cantidad_por_unidad) VALUES (?, ?, ?, 1)",
				UUID.randomUUID(), operacionProducto, articulo);
		String datosLote = "{\"articuloId\":\"%s\",\"codigo\":\"%s\"}".formatted(articulo, caso);
		datosLote = producido ? agregarCampo(datosLote, "operacionOrigenId", operacion.toString())
				: agregarCampo(datosLote, "areaId", area);
		UUID lote = UUID.fromString(altaComo("lotes", datosLote, inventario).path("id").asText());
		if (inicial > 0) {
			altaComo("movimientos-inventario", datosMovimiento("ENTRADA", articulo, almacen, lote, inicial, UUID.randomUUID()), inventario);
		}
		return new LoteCalidadPrueba(articulo, almacen, lote, orden, operacion, calidadId, user("calidad-lote-" + caso),
				inventario, produccion, externo);
	}

	private record LoteCalidadPrueba(UUID articulo, UUID almacen, UUID lote, UUID orden, UUID operacion, String calidadId,
			RequestPostProcessor calidad, RequestPostProcessor inventario, RequestPostProcessor produccion,
			RequestPostProcessor externo) {
	}

	private static String datosBloqueoCalidad(LoteCalidadPrueba caso, int cantidad, UUID clave, String usos) {
		return """
				{"loteId":"%s","almacenId":"%s","cantidad":%d,"usosRestringidos":[%s],
				 "motivo":"Control de calidad","claveOperacion":"%s"}
				""".formatted(caso.lote(), caso.almacen(), cantidad, usos, clave);
	}

	private static String datosDisposicionCalidad(String bloqueo, String decision, int cantidad) {
		return """
				{"bloqueoId":"%s","decision":"%s","cantidad":%d,
				 "justificacion":"Decisión documentada","claveOperacion":"%s"}
				""".formatted(bloqueo, decision, cantidad, UUID.randomUUID());
	}

	private static String datosReservaCalidad(LoteCalidadPrueba caso, int cantidad) {
		return """
				{"articuloId":"%s","almacenId":"%s","loteId":"%s","ordenId":"%s","cantidad":%d,"estado":"ACTIVA"}
				""".formatted(caso.articulo(), caso.almacen(), caso.lote(), caso.orden(), cantidad);
	}

	private static String salidaCalidad(LoteCalidadPrueba caso, int cantidad) {
		return agregarCampo(datosMovimiento("SALIDA", caso.articulo(), caso.almacen(), caso.lote(), cantidad, UUID.randomUUID()),
				"operacionOrdenId", caso.operacion().toString());
	}

	private static String claveConfirmacionCalidad() {
		return "{\"claveOperacion\":\"%s\"}".formatted(UUID.randomUUID());
	}

	private JsonNode confirmarCalidad(String disposicion, String datos, RequestPostProcessor actor) throws Exception {
		return deserializar(enviarAlta("disposiciones-lote/" + disposicion + "/confirmar", datos, actor).andExpect(status().isOk()));
	}

	private JsonNode saldoCalidad(LoteCalidadPrueba caso) throws Exception {
		return saldoDe(consultarExistencias("/api/v1/existencias-inventario?loteId=" + caso.lote(), caso.inventario()),
				caso.articulo(), "LOTE");
	}

	private void comprobarSaldoCalidad(LoteCalidadPrueba caso, int fisico, int bloqueado, int disponible) throws Exception {
		var saldo = saldoCalidad(caso);
		assertThat(saldo.path("existentes").asInt()).isEqualTo(fisico);
		assertThat(saldo.path("bloqueadas").asInt()).isEqualTo(bloqueado);
		assertThat(saldo.path("disponibles").asInt()).isEqualTo(disponible);
	}

	private static String datosMovimiento(String tipo, UUID articulo, UUID almacen, UUID lote,
	                                     int cantidad, UUID clave) {
		return """
				{"tipo":"%s","articuloId":"%s","almacenId":"%s","loteId":"%s","cantidad":%s,"claveOperacion":"%s"}
				""".formatted(tipo, articulo, almacen, lote, cantidad, clave);
	}

	@Test
	void recuperaPorcionesYReintentosDesdeElLoteYProtegeElResultadoFinal() throws Exception {
		var actor = user("operador");
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea de trazabilidad de porciones"));
		String operacion = configurarConsolidacionParaPrueba(orden, actor);
		String turno = alta("turnos", """
				{"nombre":"Turno de porciones","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		jdbc.update("UPDATE ordenes_produccion SET estado = 'EN_PRODUCCION' WHERE id = ?", UUID.fromString(orden));
		String registro = alta("registros-produccion", """
				{"operacionOrdenId":"%s","turnoId":"%s","claveOperacion":"%s",
				 "total":100,"aceptadas":100,"rechazadas":0,"pendientes":0}
				""".formatted(operacion, turno, UUID.randomUUID())).path("id").asText();
		UUID lote = UUID.randomUUID();
		jdbc.update("INSERT INTO lotes (id, codigo, operacion_origen_id) VALUES (?, ?, ?)",
				lote, "POR-" + lote, UUID.fromString(operacion));
		String rutaLote = "lotes/" + lote + "/porciones";
		String raiz = altaComo(rutaLote, """
				{"registroProduccionId":"%s"}
				""".formatted(registro), actor).path("id").asText();
		String division = """
				{"cantidades":[60,40],"claveOperacion":"%s"}
				""".formatted(UUID.randomUUID());
		String rutaDivision = "porciones-lote/" + raiz + "/divisiones";
		var hijas = altaComo(rutaDivision, division, actor);
		assertThat(altaComo(rutaDivision, division, actor)).isEqualTo(hijas);
		String rutaPasos = "porciones-lote/" + hijas.get(0).path("id").asText() + "/pasos";
		String reproceso = """
				{"operacionOrdenId":"%s","tipo":"REPROCESO","claveOperacion":"%s"}
				""".formatted(operacion, UUID.randomUUID());
		var paso = altaComo(rutaPasos, reproceso, actor);
		assertThat(altaComo(rutaPasos, reproceso, actor)).isEqualTo(paso);
		mvc.perform(get("/api/v1/" + rutaLote).with(actor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(3))
				.andExpect(jsonPath("$[0].porcion.estado").value("DIVIDIDA"));
		enviarReporteAvance(orden, datosReporteAvance(turno, 0, 100, 100, 0, true).toString(), actor)
				.andExpect(status().isCreated());
		enviarAlta(rutaPasos, """
				{"operacionOrdenId":"%s","tipo":"DESCARTE","claveOperacion":"%s"}
				""".formatted(operacion, UUID.randomUUID()), actor)
				.andExpect(status().isConflict());
	}

	@Test
	void creaLaPorcionRaizConElTotalDeLaUltimaCorreccionDelAvance() throws Exception {
		String orden = ordenParaCorreccion();
		String avance = crearAvanceParaCorreccion(orden);
		String rutaLote = rutaPorcionesParaCorreccion(orden);
		var actor = user("operador");
		String recurso = "correcciones-produccion";
		var primera = altaComo(recurso, datosCorreccion("AVANCE_OPERACION", avance).toString(), actor);
		var solicitud = datosCorreccion("AVANCE_OPERACION", avance)
				.put("ultimaCorreccionIdEsperada", primera.path("id").asText());
		solicitud.putObject("cantidades").put("procesadas", 3).put("aceptadas", 2)
				.put("rechazadas", 1).put("pendientes", 0);
		var correccion = altaComo(recurso, solicitud.toString(), actor);

		String cuerpo = jsonMapper.createObjectNode().put("registroProduccionId", avance).toString();
		var raiz = altaComo(rutaLote, cuerpo, actor);
		assertThat(raiz.path("cantidad").asInt()).isEqualTo(3);
		assertThat(altaComo(rutaLote, cuerpo, actor)).isEqualTo(raiz);
		assertThat(altaComo(recurso, solicitud.toString(), actor)).isEqualTo(correccion);
		assertThat(jdbc.queryForObject("SELECT total FROM registros_produccion WHERE id = ?", Integer.class,
				UUID.fromString(avance))).isEqualTo(4);
	}

	@Test
	void conservaLaCantidadDeLasPorcionesExistentesYPermiteReclasificarElAvance() throws Exception {
		String orden = ordenParaCorreccion();
		String avance = crearAvanceParaCorreccion(orden);
		String rutaLote = rutaPorcionesParaCorreccion(orden);
		var actor = user("operador");
		String cuerpo = jsonMapper.createObjectNode().put("registroProduccionId", avance).toString();
		String raiz = altaComo(rutaLote, cuerpo, actor).path("id").asText();
		altaComo("porciones-lote/" + raiz + "/divisiones", """
				{"cantidades":[1,3],"claveOperacion":"%s"}
				""".formatted(UUID.randomUUID()), actor);

		var reduccion = datosCorreccion("AVANCE_OPERACION", avance);
		reduccion.putObject("cantidades").put("procesadas", 3).put("aceptadas", 3)
				.put("rechazadas", 0).put("pendientes", 0);
		enviarAlta("correcciones-produccion", reduccion.toString(), actor).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail")
						.value("El total corregido debe coincidir con la cantidad de la porción raíz existente."));
		var reclasificacion = altaComo("correcciones-produccion",
				datosCorreccion("AVANCE_OPERACION", avance).toString(), actor);
		assertThat(reclasificacion.path("revision").asLong()).isEqualTo(1);
		mvc.perform(get("/api/v1/" + rutaLote).with(actor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(3))
				.andExpect(jsonPath("$[0].porcion.cantidad").value(4))
				.andExpect(jsonPath("$[0].porcion.estado").value("DIVIDIDA"));
	}

	@Test
	void serializaLaCreacionDePorcionesConUnaCorreccionDelMismoAvance() throws Exception {
		String orden = ordenParaCorreccion();
		String avance = crearAvanceParaCorreccion(orden);
		String rutaLote = rutaPorcionesParaCorreccion(orden);
		var actor = user("operador");
		String cuerpo = jsonMapper.createObjectNode().put("registroProduccionId", avance).toString();
		var solicitud = datosCorreccion("AVANCE_OPERACION", avance);
		solicitud.putObject("cantidades").put("procesadas", 3).put("aceptadas", 3)
				.put("rechazadas", 0).put("pendientes", 0);
		var barrera = new CyclicBarrier(2);
		int resultadoCorreccion;
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var altaRaiz = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return altaComo(rutaLote, cuerpo, actor);
			});
			var altaCorreccion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarAlta("correcciones-produccion", solicitud.toString(), actor)
						.andReturn().getResponse().getStatus();
			});
			resultadoCorreccion = altaCorreccion.get(15, TimeUnit.SECONDS);
			assertThat(resultadoCorreccion).isIn(201, 409);
			assertThat(altaRaiz.get(15, TimeUnit.SECONDS).path("cantidad").asInt())
					.isEqualTo(resultadoCorreccion == 201 ? 3 : 4);
		}
		mvc.perform(get("/api/v1/correcciones-produccion/contexto").param("tipoOrigen", "AVANCE_OPERACION")
				.param("origenId", avance).with(actor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.cantidades.procesadas").value(resultadoCorreccion == 201 ? 3 : 4));
	}

	private String rutaPorcionesParaCorreccion(String orden) {
		UUID lote = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO lotes (id, codigo, operacion_origen_id)
				SELECT ?, ?, operacion_consolidacion_id FROM ordenes_produccion WHERE id = ?
				""", lote, "POR-" + lote, UUID.fromString(orden));
		return "lotes/" + lote + "/porciones";
	}

	@Test
	void guardaCorreccionesDeAvanceConRevisionYReintentoExacto() throws Exception {
		var supervisor = usuarioDeArea("supervisor-revision-correccion", areaPruebas, "SUPERVISION_PRODUCCION");
		var operario = usuarioDeArea("operario-correccion", areaPruebas, "OPERACION");
		var ajeno = usuarioDeArea("supervisor-correccion-ajeno", altaArea("Área ajena a correcciones"),
				"SUPERVISION_PRODUCCION");
		String avance = crearAvanceParaCorreccion(ordenParaCorreccion());
		String recurso = "correcciones-produccion";
		mvc.perform(get("/api/v1/" + recurso + "/contexto").param("tipoOrigen", "AVANCE_OPERACION")
				.param("origenId", avance).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.unidad").value("ud")).andExpect(jsonPath("$.cantidades.aceptadas").value(4))
				.andExpect(jsonPath("$.ultimaCorreccionId").isEmpty());

		var solicitud = datosCorreccion("AVANCE_OPERACION", avance);
		var sinRevision = solicitud.deepCopy();
		sinRevision.remove("ultimaCorreccionIdEsperada");
		enviarAlta(recurso, sinRevision.toString(), supervisor).andExpect(status().isBadRequest());
		enviarAlta(recurso, solicitud.deepCopy().put("responsableId", UUID.randomUUID().toString()).toString(), supervisor)
				.andExpect(status().isBadRequest());
		enviarAlta(recurso, solicitud.toString(), operario).andExpect(status().isForbidden());
		enviarAlta(recurso, solicitud.toString(), ajeno).andExpect(status().isNotFound());

		var precisas = solicitud.putObject("cantidades");
		var aceptadas = new java.math.BigDecimal("3.123456789012345678901234567890");
		var rechazadas = new java.math.BigDecimal("4").subtract(aceptadas);
		precisas.put("procesadas", 4).put("aceptadas", aceptadas).put("rechazadas", rechazadas).put("pendientes", 0);
		var primera = altaComo(recurso, solicitud.toString(), supervisor);
		String id = primera.path("id").asText();
		assertThat(primera.path("revision").asLong()).isEqualTo(1);
		assertThat(primera.path("valoresAnteriores").path("aceptadas").asInt()).isEqualTo(4);
		assertThat(altaComo(recurso, solicitud.toString(), supervisor)).isEqualTo(primera);
		var siguiente = datosCorreccion("AVANCE_OPERACION", avance);
		enviarAlta(recurso, siguiente.toString(), supervisor).andExpect(status().isConflict());

		siguiente.put("ultimaCorreccionIdEsperada", id);
		var segunda = altaComo(recurso, siguiente.toString(), supervisor);
		assertThat(segunda.path("revision").asLong()).isEqualTo(2);
		assertThat(segunda.path("correccionAnteriorId").asText()).isEqualTo(id);
		assertThat(segunda.path("valoresAnteriores").path("aceptadas").decimalValue()).isEqualByComparingTo(aceptadas);
		mvc.perform(get("/api/v1/" + recurso + "/contexto").param("tipoOrigen", "AVANCE_OPERACION")
				.param("origenId", avance).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.cantidades.aceptadas").value(3))
				.andExpect(jsonPath("$.ultimaCorreccionId").value(segunda.path("id").asText()));
		assertThat(altaComo(recurso, solicitud.toString(), supervisor)).isEqualTo(primera);
		enviarAlta(recurso, solicitud.deepCopy().put("ultimaCorreccionIdEsperada", id).toString(), supervisor)
				.andExpect(status().isConflict());
		enviarAlta(recurso, solicitud.deepCopy().put("motivo", "Cambió el motivo").toString(), supervisor)
				.andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT aceptadas FROM registros_produccion WHERE id = ?",
				Integer.class, UUID.fromString(avance))).isEqualTo(4);
		mvc.perform(get("/api/v1/" + recurso + "/{id}", id).with(ajeno)).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/" + recurso + "/{id}", id).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.origenId").value(avance));
		mvc.perform(put("/api/v1/" + recurso + "/{id}", id).with(supervisor).with(csrf()))
				.andExpect(status().isForbidden());
		mvc.perform(delete("/api/v1/" + recurso + "/{id}", id).with(supervisor).with(csrf()))
				.andExpect(status().isForbidden());
	}

	@Test
	void serializaDosCorreccionesSobreElMismoAvance() throws Exception {
		String avance = crearAvanceParaCorreccion(ordenParaCorreccion());
		var supervisor = usuarioDeArea("supervisor-correccion-concurrente", areaPruebas, "SUPERVISION_PRODUCCION");
		var otro = usuarioDeArea("otro-supervisor-correccion", areaPruebas, "SUPERVISION_PRODUCCION");
		String primera = datosCorreccion("AVANCE_OPERACION", avance).toString();
		String segunda = datosCorreccion("AVANCE_OPERACION", avance).toString();
		var barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var resultado1 = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarAlta("correcciones-produccion", primera, supervisor).andReturn().getResponse().getStatus();
			});
			var resultado2 = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarAlta("correcciones-produccion", segunda, otro).andReturn().getResponse().getStatus();
			});
			assertThat(new int[]{resultado1.get(15, TimeUnit.SECONDS), resultado2.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(201, 409);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM correcciones_produccion WHERE registro_id = ?",
				Long.class, UUID.fromString(avance))).isEqualTo(1L);
	}

	@Test
	void exigeHabilitacionVigenteDelAreaYAuditaSuRetiro() throws Exception {
		String orden = ordenParaCorreccion();
		String avance = crearAvanceParaCorreccion(orden);
		jdbc.update("UPDATE ordenes_produccion SET estado = 'CERRADA' WHERE id = ?", UUID.fromString(orden));
		String identidad = "supervisor-orden-cerrada";
		String supervisorId = altaUsuario(identidad, areaPruebas, true);
		asignarRol(supervisorId, "SUPERVISION_PRODUCCION");
		var supervisor = user(identidad);
		String recurso = "correcciones-produccion";
		String habilitaciones = recurso + "/habilitaciones-orden-cerrada";
		var solicitud = datosCorreccion("AVANCE_OPERACION", avance);
		enviarAlta(recurso, solicitud.toString(), supervisor).andExpect(status().isForbidden());

		String otraArea = altaArea("Área de habilitación distinta");
		jdbc.update("UPDATE usuarios SET areas_ids = ARRAY[?::uuid, ?::uuid] WHERE id = ?",
				UUID.fromString(areaPruebas), UUID.fromString(otraArea), UUID.fromString(supervisorId));
		String habilitacionOtraArea = jsonMapper.createObjectNode()
				.put("usuarioId", supervisorId).put("areaId", otraArea).toString();
		altaComo(habilitaciones, habilitacionOtraArea, user("administrador"));
		enviarAlta(recurso, solicitud.toString(), supervisor).andExpect(status().isForbidden());

		String altaHabilitacion = jsonMapper.createObjectNode()
				.put("usuarioId", supervisorId).put("areaId", areaPruebas).toString();
		enviarAlta(habilitaciones, altaHabilitacion, supervisor).andExpect(status().isForbidden());
		var habilitacion = altaComo(habilitaciones, altaHabilitacion, user("administrador"));
		String habilitacionId = habilitacion.path("id").asText();
		enviarAlta(habilitaciones, altaHabilitacion, user("administrador")).andExpect(status().isConflict());
		var correccion = altaComo(recurso, solicitud.toString(), supervisor);
		assertThat(correccion.path("habilitacionId").asText()).isEqualTo(habilitacionId);
		assertThat(correccion.path("responsableId").asText()).isEqualTo(supervisorId);
		mvc.perform(delete("/api/v1/" + habilitaciones + "/{id}", habilitacionId)
				.with(user("administrador")).with(csrf())).andExpect(status().isNoContent());
		assertThat(altaComo(recurso, solicitud.toString(), supervisor)).isEqualTo(correccion);
		var nueva = datosCorreccion("AVANCE_OPERACION", avance)
				.put("ultimaCorreccionIdEsperada", correccion.path("id").asText());
		enviarAlta(recurso, nueva.toString(), supervisor).andExpect(status().isForbidden());
		assertThat(jdbc.queryForList("SELECT accion FROM auditoria_cambios WHERE registro_id = ?",
				String.class, UUID.fromString(habilitacionId)))
				.containsExactlyInAnyOrder("OTORGAR_HABILITACION", "RETIRAR_HABILITACION");
		assertThat(jdbc.queryForObject("SELECT estado FROM ordenes_produccion WHERE id = ?",
				String.class, UUID.fromString(orden))).isEqualTo("CERRADA");
	}

	@Test
	void aplicaLaUltimaCorreccionGlobalYConservaElReporteOriginal() throws Exception {
		String orden = ordenParaCorreccion();
		var actor = user("operador");
		String turno = turnoParaCorreccion();
		String avance = crearAvanceParaCorreccion(orden);
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo = 100 WHERE id = ?", UUID.fromString(orden));
		String recurso = "correcciones-produccion";
		var parcial = deserializar(enviarReporteAvance(orden,
				datosReporteAvance(turno, 0, 3, 3, 0, false).toString(), actor).andExpect(status().isCreated()));
		var solicitudParcial = datosCorreccion("REPORTE_GLOBAL", parcial.path("id").asText());
		var correccionParcial = altaComo(recurso, solicitudParcial.toString(), actor);
		var reporteFinal = datosReporteAvance(turno, 1, 100, 95, 5, true)
				.put("ultimaCorreccionIdEsperada", correccionParcial.path("id").asText());
		var resultado = deserializar(enviarReporteAvance(orden, reporteFinal.toString(), actor)
				.andExpect(status().isCreated()));
		assertThat(altaComo(recurso, solicitudParcial.toString(), actor)).isEqualTo(correccionParcial);
		var nuevaParcial = datosCorreccion("REPORTE_GLOBAL", parcial.path("id").asText())
				.put("ultimaCorreccionIdEsperada", correccionParcial.path("id").asText());
		enviarAlta(recurso, nuevaParcial.toString(), actor).andExpect(status().isConflict());
		var solicitud = datosCorreccion("REPORTE_GLOBAL", resultado.path("id").asText());
		solicitud.putObject("cantidades").put("procesadas", 100).put("aceptadas", 96)
				.put("rechazadas", 4).put("pendientes", 0);
		var conPendientes = solicitud.deepCopy();
		conPendientes.putObject("cantidades").put("procesadas", 4).put("aceptadas", 3)
				.put("rechazadas", 0).put("pendientes", 1);
		enviarAlta(recurso, conPendientes.toString(), actor).andExpect(status().isBadRequest());
		var correccion = altaComo(recurso, solicitud.toString(), actor);
		assertThat(correccion.path("reporteId").asText()).isEqualTo(resultado.path("id").asText());
		assertThat(correccion.path("registroId").isNull()).isTrue();
		mvc.perform(get("/api/v1/" + recurso + "/{id}", correccion.path("id").asText()).with(actor))
				.andExpect(status().isOk());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/avance", orden).with(actor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CONFIRMADO"))
				.andExpect(jsonPath("$.revision").value(2))
				.andExpect(jsonPath("$.ultimaCorreccionId").value(correccion.path("id").asText()))
				.andExpect(jsonPath("$.aceptadas").value(96))
				.andExpect(jsonPath("$.aceptadasFaltantes").value(4));

		var siguiente = datosCorreccion("REPORTE_GLOBAL", resultado.path("id").asText())
				.put("ultimaCorreccionIdEsperada", correccion.path("id").asText());
		siguiente.putObject("cantidades").put("procesadas", 105).put("aceptadas", 101)
				.put("rechazadas", 4).put("pendientes", 0);
		var segundaCorreccion = altaComo(recurso, siguiente.toString(), actor);
		assertThat(altaComo(recurso, solicitud.toString(), actor)).isEqualTo(correccion);
		altaComo(recurso, datosCorreccion("AVANCE_OPERACION", avance).toString(), actor);
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/avance", orden).with(actor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CONFIRMADO"))
				.andExpect(jsonPath("$.revision").value(2))
				.andExpect(jsonPath("$.ultimaCorreccionId").value(segundaCorreccion.path("id").asText()))
				.andExpect(jsonPath("$.procesadas").value(105))
				.andExpect(jsonPath("$.aceptadas").value(101))
				.andExpect(jsonPath("$.rechazadas").value(4))
				.andExpect(jsonPath("$.pendientes").value(0))
				.andExpect(jsonPath("$.aceptadasFaltantes").value(0));

		mvc.perform(get("/api/v1/ordenes-produccion/{id}/avance/reportes", orden)
				.param("sort", "revision,desc").with(actor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].id").value(resultado.path("id").asText()))
				.andExpect(jsonPath("$.content[0].procesadas").value(100))
				.andExpect(jsonPath("$.content[0].aceptadas").value(95));
		assertThat(deserializar(enviarReporteAvance(orden, reporteFinal.toString(), actor)
				.andExpect(status().isCreated()))).isEqualTo(resultado);
		var ajeno = usuarioDeArea("operario-acumulado-corregido-ajeno", altaArea("Área ajena al acumulado"),
				"OPERACION");
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/avance", orden).with(ajeno))
				.andExpect(status().isNotFound());
	}

	@Test
	void leeLasCantidadesHistoricasConLaPrecisionDePostgreSqlAlCorregir() throws Exception {
		String orden = ordenParaCorreccion();
		String turno = turnoParaCorreccion();
		var actor = user("operador");
		var original = deserializar(enviarReporteAvance(orden,
				datosReporteAvance(turno, 0, 4, 4, 0, false).toString(), actor).andExpect(status().isCreated()));
		UUID reporteId = UUID.fromString(original.path("id").asText());
		var medicionHistorica = java.math.BigDecimal.ONE.movePointLeft(1024);
		jdbc.update("UPDATE reportes_avance_orden SET procesadas = ?, aceptadas = ? WHERE id = ?",
				medicionHistorica, medicionHistorica, reporteId);

		String recurso = "correcciones-produccion";
		var solicitud = datosCorreccion("REPORTE_GLOBAL", reporteId.toString());
		var guardada = altaComo(recurso, solicitud.toString(), actor);
		var respuesta = deserializar(mvc.perform(get("/api/v1/" + recurso + "/{id}", guardada.path("id").asText())
				.with(actor)).andExpect(status().isOk()));
		assertThat(respuesta.path("valoresAnteriores").path("aceptadas").decimalValue())
				.isEqualByComparingTo(medicionHistorica);
		assertThat(respuesta.path("valoresNuevos").path("aceptadas").asInt()).isEqualTo(3);
	}

	@Test
	void validaUnReporteNuevoContraLaCorreccionVigenteYConservaReintentos() throws Exception {
		String orden = ordenParaCorreccion();
		String turno = turnoParaCorreccion();
		var actor = user("operador");
		var reporte = datosReporteAvance(turno, 0, 100, 95, 5, false);
		var original = deserializar(enviarReporteAvance(orden, reporte.toString(), actor)
				.andExpect(status().isCreated()));
		var solicitud = datosCorreccion("REPORTE_GLOBAL", original.path("id").asText());
		solicitud.putObject("cantidades").put("procesadas", 110).put("aceptadas", 107)
				.put("rechazadas", 2).put("pendientes", 1);
		var correccion = altaComo("correcciones-produccion", solicitud.toString(), actor);
		String correccionId = correccion.path("id").asText();
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/avance", orden).with(actor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PARCIAL"))
				.andExpect(jsonPath("$.ultimaCorreccionId").value(correccionId))
				.andExpect(jsonPath("$.pendientes").value(1));
		assertThat(deserializar(enviarReporteAvance(orden, reporte.toString(), actor)
				.andExpect(status().isCreated()))).isEqualTo(original);

		var siguiente = datosReporteAvance(turno, 1, 112, 110, 2, false);
		enviarReporteAvance(orden, siguiente.toString(), actor).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Cambió la corrección del reporte. Consulte el avance vigente."));
		enviarReporteAvance(orden, siguiente.deepCopy().put("ultimaCorreccionIdEsperada", UUID.randomUUID().toString())
				.toString(), actor).andExpect(status().isConflict());
		var menosProcesadas = datosReporteAvance(turno, 1, 105, 103, 2, false)
				.put("ultimaCorreccionIdEsperada", correccionId);
		enviarReporteAvance(orden, menosProcesadas.toString(), actor).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail")
						.value("Las procesadas acumuladas no pueden ser menores que las del reporte vigente."));
		var menosDescartes = datosReporteAvance(turno, 1, 112, 111, 1, false)
				.put("ultimaCorreccionIdEsperada", correccionId);
		enviarReporteAvance(orden, menosDescartes.toString(), actor).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Reducir los descartes registrados requiere una corrección."));
		siguiente.put("ultimaCorreccionIdEsperada", correccionId);
		var guardado = deserializar(enviarReporteAvance(orden, siguiente.toString(), actor)
				.andExpect(status().isCreated()));
		assertThat(deserializar(enviarReporteAvance(orden, siguiente.toString(), actor)
				.andExpect(status().isCreated()))).isEqualTo(guardado);
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/avance", orden).with(actor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2))
				.andExpect(jsonPath("$.ultimaCorreccionId").isEmpty())
				.andExpect(jsonPath("$.aceptadas").value(110));
	}

	@Test
	void serializaUnaCorreccionGlobalYUnReporteNuevoBasadosEnElMismoAcumulado() throws Exception {
		String orden = ordenParaCorreccion();
		String turno = turnoParaCorreccion();
		var actor = user("operador");
		var original = deserializar(enviarReporteAvance(orden,
				datosReporteAvance(turno, 0, 4, 4, 0, false).toString(), actor).andExpect(status().isCreated()));
		String solicitud = datosCorreccion("REPORTE_GLOBAL", original.path("id").asText()).toString();
		String nuevo = datosReporteAvance(turno, 1, 5, 4, 1, false).toString();
		var supervisor = usuarioDeArea("supervisor-reporte-y-correccion", areaPruebas, "SUPERVISION_PRODUCCION");
		var barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var correccion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarAlta("correcciones-produccion", solicitud, supervisor).andReturn().getResponse().getStatus();
			});
			var reporte = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarReporteAvance(orden, nuevo, actor).andReturn().getResponse().getStatus();
			});
			assertThat(new int[]{correccion.get(15, TimeUnit.SECONDS), reporte.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(201, 409);
		}
	}

	private String ordenParaCorreccion() throws Exception {
		String orden = guardarOrdenProgramada(altaLineaPersonal("Línea para correcciones de producción"));
		configurarConsolidacionParaPrueba(orden, user("operador"));
		jdbc.update("UPDATE ordenes_produccion SET estado = 'EN_PRODUCCION' WHERE id = ?", UUID.fromString(orden));
		return orden;
	}

	private String crearAvanceParaCorreccion(String orden) throws Exception {
		String operacion = jdbc.queryForObject("SELECT operacion_consolidacion_id FROM ordenes_produccion WHERE id = ?",
				UUID.class, UUID.fromString(orden)).toString();
		return alta("registros-produccion", datosAvance(operacion, turnoParaCorreccion())).path("id").asText();
	}

	private String turnoParaCorreccion() throws Exception {
		return alta("turnos", """
				{"nombre":"Turno para corregir producción","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
	}

	private tools.jackson.databind.node.ObjectNode datosCorreccion(String tipoOrigen, String origen) {
		var solicitud = jsonMapper.createObjectNode().put("tipoOrigen", tipoOrigen).put("origenId", origen)
				.putNull("ultimaCorreccionIdEsperada").put("claveOperacion", UUID.randomUUID().toString())
				.put("motivo", "Se revisó la clasificación.");
		solicitud.putObject("cantidades").put("procesadas", 4).put("aceptadas", 3)
				.put("rechazadas", 1).put("pendientes", 0);
		return solicitud;
	}

	private String configurarConsolidacionParaPrueba(String orden, RequestPostProcessor supervisor) throws Exception {
		String version = altaVersionParaOrden(true);
		jdbc.update("UPDATE ordenes_produccion SET version_id = ? WHERE id = ?",
				UUID.fromString(version), UUID.fromString(orden));
		String operacionProducto = altaOperacionProducto(version, "Operación de consolidación", 1);
		String operacion = altaComo("operaciones-orden", """
				{"ordenId":"%s","operacionProductoId":"%s","secuencia":1}
				""".formatted(orden, operacionProducto), supervisor).path("id").asText();
		mvc.perform(put("/api/v1/ordenes-produccion/{id}/operacion-consolidacion", orden)
				.with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(jsonMapper.createObjectNode().put("operacionOrdenId", operacion).toString()))
				.andExpect(status().isNoContent());
		return operacion;
	}

	private tools.jackson.databind.node.ObjectNode datosReporteAvance(String turno, long revision, int procesadas,
			int aceptadas, int rechazadas, boolean resultadoFinal) {
		return jsonMapper.createObjectNode().put("turnoId", turno).put("revisionAnterior", revision)
				.put("claveOperacion", UUID.randomUUID().toString()).put("procesadas", procesadas)
				.put("aceptadas", aceptadas).put("rechazadas", rechazadas).put("pendientes", 0)
				.put("resultadoFinal", resultadoFinal).put("descripcion", "Reporte de producción");
	}

	private ResultActions enviarReporteAvance(String orden, String datos, RequestPostProcessor usuario) throws Exception {
		return mvc.perform(post("/api/v1/ordenes-produccion/{id}/avance/reportes", orden).with(usuario).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datos));
	}

	@Test
	void consultaLineasCompatiblesConTodasLasOperacionesDeLaVersion() throws Exception {
		String ruta = "/api/v1/ordenes-produccion/{id}/lineas-compatibles";
		var supervisor = usuarioDeArea("supervisor-compatibilidad-linea", areaPruebas, "SUPERVISION_PRODUCCION");
		var operador = usuarioDeArea("operador-compatibilidad-linea", areaPruebas, "OPERACION");
		String areaAjena = altaArea("Área ajena de compatibilidad");
		var supervisorAjeno = usuarioDeArea("supervisor-ajeno-compatibilidad-linea", areaAjena, "SUPERVISION_PRODUCCION");
		var responsableAjeno = usuarioDeArea("mantenimiento-ajeno-compatibilidad", areaAjena, "RESPONSABLE_MANTENIMIENTO");
		String directa = altaLineaPersonal("A - Compatibilidad directa");
		String porMaquina = altaLineaPersonal("B - Compatibilidad por máquina");
		String inconsistente = altaLineaPersonal("C - Compatibilidad inconsistente");
		String desactivada = altaLineaPersonal("D - Compatibilidad línea inactiva");
		String incompleta = altaLineaPersonal("E - Compatibilidad parcial");
		String deOtraArea = altaComo("lineas", """
				{"nombre":"F - Compatibilidad otra área","areaId":"%s","activo":true}
				""".formatted(areaAjena), responsableAjeno).path("id").asText();
		String producto = alta("productos", """
				{"codigo":"%s","nombre":"Producto de compatibilidad","unidad":"ud","activo":true}
				""".formatted("PROD-COMP-" + UUID.randomUUID())).path("id").asText();
		String version = alta("versiones-producto", """
				{"productoId":"%s","version":1}
				""".formatted(producto)).path("id").asText();
		String otraVersion = alta("versiones-producto", """
				{"productoId":"%s","version":2}
				""".formatted(producto)).path("id").asText();
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor)
				.path("id").asText();

		mvc.perform(get(ruta, guardarOrdenProgramada(directa)).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("SIN_VERSION"));
		mvc.perform(get(ruta, orden).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("SIN_OPERACIONES"))
				.andExpect(jsonPath("$.pagina.totalElementos").value(0));

		String corte = altaOperacionProducto(version, "Corte", 1);
		String empaque = altaOperacionProducto(version, "Empaque", 2);
		String otroEmpaque = altaOperacionProducto(otraVersion, "Empaque", 1);
		for (String linea : List.of(directa, porMaquina, inconsistente, desactivada, incompleta)) {
			altaRecursoParaCompatibilidad(corte, linea, null, supervisor);
		}
		mvc.perform(get(ruta, orden).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("SIN_COBERTURA_COMPLETA"))
				.andExpect(jsonPath("$.lineas").isEmpty());

		String maquinaActiva = alta("maquinas", """
				{"codigo":"%s","lineaId":"%s","activo":true}
				""".formatted("MAQ-COMP-" + UUID.randomUUID(), porMaquina)).path("id").asText();
		String maquinaInactiva = alta("maquinas", """
				{"codigo":"%s","lineaId":"%s","activo":true}
				""".formatted("MAQ-COMP-" + UUID.randomUUID(), incompleta)).path("id").asText();
		altaRecursoParaCompatibilidad(empaque, directa, null, supervisor);
		altaRecursoParaCompatibilidad(empaque, null, maquinaActiva, supervisor);
		altaRecursoParaCompatibilidad(empaque, porMaquina, maquinaActiva, supervisor);
		altaRecursoParaCompatibilidad(empaque, inconsistente, maquinaActiva, supervisor);
		altaRecursoParaCompatibilidad(empaque, desactivada, null, supervisor);
		altaRecursoParaCompatibilidad(empaque, null, maquinaInactiva, supervisor);
		altaRecursoParaCompatibilidad(otroEmpaque, incompleta, null, supervisor);
		altaRecursoParaCompatibilidad(corte, deOtraArea, null, supervisorAjeno);
		altaRecursoParaCompatibilidad(empaque, deOtraArea, null, supervisorAjeno);
		jdbc.update("UPDATE maquinas SET activo = false WHERE id = ?", UUID.fromString(maquinaInactiva));
		jdbc.update("UPDATE lineas SET activo = false WHERE id = ?", UUID.fromString(desactivada));

		mvc.perform(get(ruta, orden).with(supervisor).param("size", "1")).andExpect(status().isOk())
				.andExpect(jsonPath("$.versionId").value(version))
				.andExpect(jsonPath("$.estado").value("DISPONIBLE"))
				.andExpect(jsonPath("$.pagina.totalElementos").value(2))
				.andExpect(jsonPath("$.lineas[0].id").value(directa));
		mvc.perform(get(ruta, orden).with(supervisor).param("size", "1").param("page", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.lineas[0].id").value(porMaquina));
		mvc.perform(get(ruta, orden).with(supervisorAjeno)).andExpect(status().isNotFound());
		mvc.perform(get(ruta, orden).with(operador)).andExpect(status().isForbidden());
	}

	@Test
	void exigeActividadAlConfigurarCompatibilidadYLaConservaEnEdiciones() throws Exception {
		var supervisor = user("operador");
		String version = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación para comprobar actividad", 1);
		var datosLinea = jsonMapper.createObjectNode().put("nombre", "Línea para comprobar actividad")
				.put("areaId", areaPruebas);
		String linea = alta("lineas", datosLinea.toString()).path("id").asText();
		String lineaMaquina = altaLineaPersonal("Línea de la máquina para comprobar actividad");
		var datosMaquina = jsonMapper.createObjectNode().put("codigo", "MAQ-ACT-" + UUID.randomUUID())
				.put("lineaId", lineaMaquina);
		String maquina = alta("maquinas", datosMaquina.toString()).path("id").asText();
		var recursoLinea = jsonMapper.createObjectNode().put("operacionId", operacion).put("lineaId", linea);
		var recursoMaquina = jsonMapper.createObjectNode().put("operacionId", operacion).put("maquinaId", maquina);

		enviarAlta("recursos-compatibles", recursoLinea.toString(), supervisor).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("La línea debe estar activa para configurar la compatibilidad."));
		enviarAlta("recursos-compatibles", recursoMaquina.toString(), supervisor).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("La máquina debe estar activa para configurar la compatibilidad."));

		String lineaRuta = "/api/v1/lineas/{id}";
		String maquinaRuta = "/api/v1/maquinas/{id}";
		for (var edicion : List.of(datosLinea.deepCopy().put("activo", true), datosLinea)) {
			mvc.perform(put(lineaRuta, linea).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
					.content(edicion.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(true));
		}
		for (var edicion : List.of(datosMaquina.deepCopy().put("activo", true), datosMaquina)) {
			mvc.perform(put(maquinaRuta, maquina).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
					.content(edicion.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(true));
		}
		enviarAlta("recursos-compatibles", recursoLinea.toString(), supervisor).andExpect(status().isCreated());
		enviarAlta("recursos-compatibles", recursoMaquina.toString(), supervisor).andExpect(status().isCreated());
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/lineas-compatibles", orden).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.pagina.totalElementos").value(2));
	}

	@Test
	void conservaElProductoDeUnaVersionUtilizadaPorUnaOrdenOSusOperaciones() throws Exception {
		var supervisor = user("operador");
		String datosProducto = """
				{"codigo":"%s","nombre":"Producto para comprobar su versión","unidad":"ud","activo":true}
				""";
		String producto = alta("productos", datosProducto.formatted("VERSION-BASE-" + UUID.randomUUID()))
				.path("id").asText();
		String otroProducto = alta("productos", datosProducto.formatted("VERSION-OTRO-" + UUID.randomUUID()))
				.path("id").asText();
		String datosVersion = "{\"productoId\":\"%s\",\"version\":%d}";
		String versionConOrden = alta("versiones-producto", datosVersion.formatted(producto, 1)).path("id").asText();
		String versionConOperacion = alta("versiones-producto", datosVersion.formatted(producto, 2)).path("id").asText();
		String versionLibre = alta("versiones-producto", datosVersion.formatted(producto, 3)).path("id").asText();
		altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, versionConOrden), supervisor);
		altaOperacionProducto(versionConOperacion, "Operación para comprobar su versión", 1);
		String ruta = "/api/v1/versiones-producto/{id}";

		for (String version : List.of(versionConOrden, versionConOperacion)) {
			for (String cambio : List.of(datosVersion.formatted(otroProducto, 4), "{\"productoId\":null,\"version\":4}")) {
				mvc.perform(put(ruta, version).with(supervisor).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(cambio))
						.andExpect(status().isConflict())
						.andExpect(jsonPath("$.detail")
								.value("No se puede cambiar el producto de una versión con órdenes u operaciones asociadas."));
			}
			mvc.perform(put(ruta, version).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
					.content(datosVersion.formatted(producto, 4)))
					.andExpect(status().isOk()).andExpect(jsonPath("$.productoId").value(producto));
		}
		mvc.perform(put(ruta, versionLibre).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datosVersion.formatted(otroProducto, 4)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.productoId").value(otroProducto));
	}

	private void altaRecursoParaCompatibilidad(String operacion, String linea, String maquina,
			RequestPostProcessor supervisor) throws Exception {
		var datos = jsonMapper.createObjectNode().put("operacionId", operacion).put("lineaId", linea)
				.put("maquinaId", maquina);
		altaComo("recursos-compatibles", datos.toString(), supervisor);
	}

	@Test
	void programacionDescuentaReservasBloqueadasYConfirmaElFaltanteDeLotesVencidos() throws Exception {
		var caso = prepararCalidadLote("hu03-calidad-vigencia", false, 25);
		var consulta = consultaProgramacionConMateriales(caso, "supervisor-programacion-calidad-vigencia");
		jdbc.update("UPDATE lotes SET vencimiento = current_date + 1 WHERE id = ?", caso.lote());
		mvc.perform(consulta).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.estado").value("FALTANTE"))
				.andExpect(jsonPath("$.materiales.requeridos[0].saldoUtilizable").value(0))
				.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(25));

		jdbc.update("UPDATE lotes SET vencimiento = current_date + 7 WHERE id = ?", caso.lote());
		altaComo("reservas-materiales", datosReservaCalidad(caso, 10), caso.inventario());
		altaComo("reservas-materiales", datosReservaCalidad(caso, 15), caso.inventario());
		mvc.perform(consulta).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.estado").value("CUBIERTO"))
				.andExpect(jsonPath("$.materiales.requeridos[0].coberturaReservada").value(25));

		String usos = "\"RESERVA\",\"CONSUMO_PRODUCCION\"";
		altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 5, UUID.randomUUID(), usos), caso.calidad());
		mvc.perform(consulta).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.estado").value("FALTANTE"))
				.andExpect(jsonPath("$.materiales.requeridos[0].coberturaReservada").value(20))
				.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(5));
		altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 20, UUID.randomUUID(), usos), caso.calidad());
		mvc.perform(consulta).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.estado").value("FALTANTE"))
				.andExpect(jsonPath("$.materiales.requeridos[0].coberturaReservada").value(0))
				.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(25));
	}

	@Test
	void programacionDescuentaElBloqueoExclusivoDeConsumoAntesYDespuesDeReservar() throws Exception {
		var caso = prepararCalidadLote("hu03-bloqueo-solo-consumo", false, 25);
		var consulta = consultaProgramacionConMateriales(caso, "supervisor-programacion-solo-consumo");
		String usos = "\"CONSUMO_PRODUCCION\"";
		altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 5, UUID.randomUUID(), usos), caso.calidad());
		mvc.perform(consulta).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.estado").value("FALTANTE"))
				.andExpect(jsonPath("$.materiales.requeridos[0].saldoUtilizable").value(20))
				.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(5));
		altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 20, UUID.randomUUID(), usos), caso.calidad());
		mvc.perform(consulta).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.estado").value("FALTANTE"))
				.andExpect(jsonPath("$.materiales.requeridos[0].saldoUtilizable").value(0))
				.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(25));
		altaComo("reservas-materiales", datosReservaCalidad(caso, 25), caso.inventario());
		mvc.perform(consulta).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.estado").value("FALTANTE"))
				.andExpect(jsonPath("$.materiales.requeridos[0].coberturaReservada").value(0))
				.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(25));
	}

	private MockHttpServletRequestBuilder consultaProgramacionConMateriales(LoteCalidadPrueba caso, String usuario) throws Exception {
		String area = jdbc.queryForObject("SELECT area_id::text FROM ordenes_produccion WHERE id = ?", String.class, caso.orden());
		var supervisor = usuarioDeArea(usuario, area, "SUPERVISION_PRODUCCION");
		String version = altaVersionParaOrden(true);
		UUID operacion = jdbc.queryForObject("SELECT operacion_producto_id FROM operaciones_orden WHERE id = ?",
				UUID.class, caso.operacion());
		jdbc.update("UPDATE operaciones_producto SET version_id = ?::uuid WHERE id = ?", version, operacion);
		jdbc.update("UPDATE ordenes_produccion SET version_id = ?::uuid, cantidad_objetivo = 25 WHERE id = ?", version, caso.orden());
		UUID linea = UUID.randomUUID();
		jdbc.update("INSERT INTO lineas (id, area_id, nombre, activo) VALUES (?, ?::uuid, 'Línea para control de materiales', true)",
				linea, area);
		altaRecursoParaCompatibilidad(operacion.toString(), linea.toString(), null, supervisor);
		Instant inicio = Instant.now().plus(3, ChronoUnit.DAYS);
		return get("/api/v1/ordenes-produccion/{id}/disponibilidad-programacion", caso.orden())
				.with(supervisor).param("lineaId", linea.toString()).param("inicioProgramado", inicio.toString())
				.param("finProgramado", inicio.plus(2, ChronoUnit.HOURS).toString());
	}

	@Test
	void programacionReconoceElCruceForzosoYConservaDisponibleElLoteDeReemplazo() throws Exception {
		var caso = prepararCalidadLote("hu03-cruce-forzoso", false, 25);
		var consulta = consultaProgramacionConMateriales(caso, "supervisor-programacion-cruce-forzoso");
		altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 25, UUID.randomUUID(), "\"CONSUMO_PRODUCCION\""), caso.calidad());
		String reserva = altaComo("reservas-materiales", datosReservaCalidad(caso, 25), caso.inventario()).path("id").asText();
		String area = jdbc.queryForObject("SELECT area_id::text FROM ordenes_produccion WHERE id=?", String.class, caso.orden());
		String datosLote = "{\"articuloId\":\"%s\",\"areaId\":\"%s\",\"codigo\":\"Reemplazo\"}".formatted(caso.articulo(), area);
		UUID reemplazo = UUID.fromString(altaComo("lotes", datosLote, caso.inventario()).path("id").asText());
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", caso.articulo(), caso.almacen(), reemplazo, 25,
				UUID.randomUUID()), caso.inventario());
		for (int i = 0; i < 2; i++) {
			mvc.perform(consulta).andExpect(status().isOk())
					.andExpect(jsonPath("$.materiales.estado").value("CUBIERTO"))
					.andExpect(jsonPath("$.materiales.requeridos[0].coberturaReservada").value(0))
					.andExpect(jsonPath("$.materiales.requeridos[0].saldoUtilizable").value(25))
					.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(0));
			if (i == 0) {
				enviarAlta("reservas-materiales/" + reserva + "/liberacion", "{\"motivo\":\"Reemplazo de lote\"}", caso.inventario())
						.andExpect(status().isOk());
			}
		}
	}

	@Test
	void programacionDistingueUnCruceInciertoDeUnoConfirmado() throws Exception {
		for (boolean vinculado : List.of(false, true)) {
			var caso = prepararCalidadLote("hu03-cruce-parcial-" + vinculado, false, 25);
			var consulta = consultaProgramacionConMateriales(caso, "supervisor-programacion-cruce-parcial-" + vinculado);
			String reserva = altaComo("reservas-materiales", datosReservaCalidad(caso, 10), caso.inventario()).path("id").asText();
			String bloqueo = datosBloqueoCalidad(caso, 5, UUID.randomUUID(), "\"CONSUMO_PRODUCCION\"");
			altaComo("bloqueos-lote", vinculado ? agregarCampo(bloqueo, "reservaId", reserva) : bloqueo, caso.calidad());
			var resultado = mvc.perform(consulta).andExpect(status().isOk());
			if (vinculado) {
				resultado.andExpect(jsonPath("$.materiales.estado").value("FALTANTE"))
						.andExpect(jsonPath("$.materiales.requeridos[0].coberturaReservada").value(5))
						.andExpect(jsonPath("$.materiales.requeridos[0].saldoUtilizable").value(15))
						.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(5));
			} else {
				resultado.andExpect(jsonPath("$.materiales.estado").value("NO_VERIFICADO"))
						.andExpect(jsonPath("$.materiales.requeridos[0].saldoUtilizable").isEmpty())
						.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").isEmpty());
			}
		}
	}

	@Test
	void consultaLosMaterialesYLaCoberturaDePersonalEntreDosTurnos() throws Exception {
		String area = altaArea("Área para disponibilidad de programación");
		var supervisor = usuarioDeArea("supervisor-disponibilidad-programacion", area, "SUPERVISION_PRODUCCION");
		var mantenimiento = usuarioDeArea("mantenimiento-disponibilidad-programacion", area, "RESPONSABLE_MANTENIMIENTO");
		var personal = usuarioDeArea("personal-disponibilidad-programacion", area, "PERSONAL");
		var ajeno = usuarioDeArea("supervisor-ajeno-disponibilidad-programacion", areaPruebas, "SUPERVISION_PRODUCCION");
		String linea = altaComo("lineas", """
				{"nombre":"Línea a programar","areaId":"%s","activo":true}
				""".formatted(area), mantenimiento).path("id").asText();
		String otraLinea = altaComo("lineas", """
				{"nombre":"Línea que ocupa personal","areaId":"%s","activo":true}
				""".formatted(area), mantenimiento).path("id").asText();
		String version = altaVersionParaOrden(true);
		String corte = altaOperacionProducto(version, "Corte para programación", 1);
		String empaque = altaOperacionProducto(version, "Empaque para programación", 2);
		String control = altaOperacionProducto(version, "Control para programación", 3);
		for (String operacion : List.of(corte, empaque, control)) {
			altaRecursoParaCompatibilidad(operacion, linea, null, supervisor);
		}
		String orden = altaComo("ordenes-produccion", datosAltaOrden(area, version), supervisor).path("id").asText();
		String articulo = alta("articulos", """
				{"codigo":"%s","nombre":"Material de la prueba","categoria":"Materia prima","unidad":"kg","activo":true,"requiereLote":false}
				""".formatted("MAT-DISP-" + UUID.randomUUID())).path("id").asText();
		String receta = "{\"operacionId\":\"%s\",\"articuloId\":\"%s\",\"cantidadPorUnidad\":%s}";
		alta("materiales-requeridos", receta.formatted(corte, articulo, "0.5"));
		alta("materiales-requeridos", receta.formatted(empaque, articulo, "1.5"));
		String curso = altaCapacitacionPersonal("CAP-DISP-PROG-" + UUID.randomUUID(), true);
		mvc.perform(put("/api/v1/lineas/{id}/requisitos-personal", linea).with(personal).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"dotacionMinima":1,"capacitaciones":[%s]}
						""".formatted(requisitoCapacitacion(curso, 1)))).andExpect(status().isOk());

		String inicio = "2026-12-10T10:00:00Z";
		String relevo = "2026-12-10T18:00:00Z";
		String ocupado = "2026-12-10T20:00:00Z";
		String fin = "2026-12-10T22:00:00Z";
		String ruta = "/api/v1/ordenes-produccion/{id}/disponibilidad-programacion";
		var consulta = get(ruta, orden).param("lineaId", linea)
				.param("inicioProgramado", inicio).param("finProgramado", fin);
		mvc.perform(consulta.with(ajeno)).andExpect(status().isNotFound());
		mvc.perform(get(ruta, orden).param("lineaId", otraLinea).param("inicioProgramado", inicio)
				.param("finProgramado", fin).with(supervisor)).andExpect(status().isConflict());
		mvc.perform(get(ruta, orden).param("lineaId", linea).param("inicioProgramado", fin)
				.param("finProgramado", inicio).with(supervisor)).andExpect(status().isBadRequest());
		mvc.perform(consulta.with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.personal.estado").value("NO_VERIFICADO"))
				.andExpect(jsonPath("$.materiales.estado").value("NO_VERIFICADO"))
				.andExpect(jsonPath("$.materiales.operacionesSinRecetaVerificada[0]").value(control))
				.andExpect(jsonPath("$.materiales.requeridos[0].cantidadRequerida").value(25))
				.andExpect(jsonPath("$.materiales.requeridos[0].saldoUtilizable").isEmpty())
				.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").isEmpty());

		UUID almacen = UUID.randomUUID();
		UUID articuloId = UUID.fromString(articulo);
		UUID ordenId = UUID.fromString(orden);
		jdbc.update("INSERT INTO almacenes (id, nombre, activo) VALUES (?, 'Almacén de programación', true)", almacen);
		String entrada = """
				INSERT INTO movimientos_inventario (id, articulo_id, almacen_id, tipo, cantidad)
				VALUES (?, ?, ?, 'ENTRADA', ?)
				""";
		jdbc.update(entrada, UUID.randomUUID(), articuloId, almacen, 10);
		jdbc.update("""
				INSERT INTO reservas_materiales (id, orden_id, articulo_id, almacen_id, cantidad, estado)
				VALUES (?, ?, ?, ?, 5, 'ACTIVA')
				""", UUID.randomUUID(), ordenId, articuloId, almacen);
		mvc.perform(consulta.with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.estado").value("FALTANTE"))
				.andExpect(jsonPath("$.materiales.requeridos[0].coberturaReservada").value(5))
				.andExpect(jsonPath("$.materiales.requeridos[0].saldoUtilizable").value(5))
				.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(15));
		jdbc.update(entrada, UUID.randomUUID(), articuloId, almacen, 20);
		mvc.perform(consulta.with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.estado").value("NO_VERIFICADO"))
				.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(0));

		String datosPersona = """
				{"identificacion":"%s","nombre":"Operario de programación","areaId":"%s","activo":true}
				""";
		String manana = altaComo("personas", datosPersona.formatted("DISP-AM-" + UUID.randomUUID(), area), personal)
				.path("id").asText();
		String tarde = altaComo("personas", datosPersona.formatted("DISP-PM-" + UUID.randomUUID(), area), personal)
				.path("id").asText();
		altaComo("periodos-personal", periodoPersona(manana, "DISPONIBILIDAD", inicio, relevo), personal);
		altaComo("periodos-personal", periodoPersona(manana, "AUSENCIA", relevo, fin), personal);
		altaComo("periodos-personal", periodoPersona(tarde, "DISPONIBILIDAD", relevo, fin), personal);
		altaComo("persona-capacitaciones", """
				{"personaId":"%s","capacitacionId":"%s","obtenidaEn":"2026-11-01"}
				""".formatted(manana, curso), personal);
		guardarAsignacionDePrueba(tarde, otraLinea, null, ocupado, fin);

		mvc.perform(consulta.with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.personal.estado").value("FALTANTE"))
				.andExpect(jsonPath("$.personal.dotacion[0].estado").value("CUBIERTO"))
				.andExpect(jsonPath("$.personal.dotacion[1].inicio").value(relevo))
				.andExpect(jsonPath("$.personal.dotacion[1].estado").value("CUBIERTO"))
				.andExpect(jsonPath("$.personal.dotacion[2].inicio").value(ocupado))
				.andExpect(jsonPath("$.personal.dotacion[2].faltantesConfirmados").value(1))
				.andExpect(jsonPath("$.personal.capacitaciones[0].capacitacionNombre").value("Capacitación de prueba"))
				.andExpect(jsonPath("$.personal.capacitaciones[0].tramos[0].estado").value("CUBIERTO"))
				.andExpect(jsonPath("$.personal.capacitaciones[0].tramos[1].estado").value("NO_VERIFICADO"));
		alta("materiales-requeridos", receta.formatted(control, articulo, "0.4"));
		mvc.perform(consulta.with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.estado").value("CUBIERTO"))
				.andExpect(jsonPath("$.materiales.requeridos[0].cantidadRequerida").value(30))
				.andExpect(jsonPath("$.materiales.requeridos[0].saldoUtilizable").value(25))
				.andExpect(jsonPath("$.materiales.requeridos[0].faltanteConfirmado").value(0));
		jdbc.update("DELETE FROM materiales_requeridos WHERE operacion_id = ?", UUID.fromString(control));
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo = NULL WHERE id = ?", ordenId);
		mvc.perform(consulta.with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.materiales.cantidadObjetivo").isEmpty())
				.andExpect(jsonPath("$.materiales.operacionesSinRecetaVerificada.length()").value(1))
				.andExpect(jsonPath("$.materiales.operacionesSinRecetaVerificada[0]").value(control))
				.andExpect(jsonPath("$.materiales.requeridos").isEmpty());
	}

	@Test
	void detectaSolapamientosDeProgramacionSinConfundirLimitesONivelesDeVerificacion() throws Exception {
		var supervisor = usuarioDeArea("supervisor-conflictos-programacion", areaPruebas, "SUPERVISION_PRODUCCION");
		var operador = usuarioDeArea("operador-conflictos-programacion", areaPruebas, "OPERACION");
		var ajeno = usuarioDeArea("ajeno-conflictos-programacion", altaArea("Área ajena de conflictos"),
				"SUPERVISION_PRODUCCION");
		String linea = altaLineaPersonal("Línea para comparar períodos");
		String otraLinea = altaLineaPersonal("Otra línea para comparar períodos");
		String version = altaVersionParaOrden(true);
		String corte = altaOperacionProducto(version, "Corte para comparar períodos", 1);
		altaRecursoParaCompatibilidad(corte, linea, null, supervisor);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String inicio = "2026-12-10T18:00:00Z";
		String fin = "2026-12-10T22:00:00Z";
		jdbc.update("""
				UPDATE ordenes_produccion SET estado = 'PROGRAMADA', linea_id = ?,
					inicio_programado = CAST(? AS timestamptz), fin_programado = CAST(? AS timestamptz) WHERE id = ?
				""", UUID.fromString(linea), inicio, fin, UUID.fromString(orden));
		guardarPeriodoDeOrden(linea, "PROGRAMADA", "2026-12-10T10:00:00Z", inicio);
		guardarPeriodoDeOrden(linea, "PROGRAMADA", fin, "2026-12-11T02:00:00Z");
		guardarPeriodoDeOrden(linea, "CANCELADA", inicio, fin);
		guardarPeriodoDeOrden(linea, "FINALIZADA", inicio, fin);
		guardarPeriodoDeOrden(linea, "BORRADOR", inicio, fin);
		guardarPeriodoDeOrden(otraLinea, "EN_PRODUCCION", inicio, fin);
		guardarPeriodoDeOrden(linea, "PROGRAMADA", null, inicio);
		guardarPeriodoDeOrden(linea, "PROGRAMADA", fin, null);

		String ruta = "/api/v1/ordenes-produccion/{id}/conflictos-programacion";
		mvc.perform(get(ruta, orden).with(supervisor).param("lineaId", linea)
				.param("inicioProgramado", inicio).param("finProgramado", fin)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estadoOrdenes").value("SIN_CONFLICTOS"))
				.andExpect(jsonPath("$.estadoMantenimiento").value("SIN_CONFLICTOS"))
				.andExpect(jsonPath("$.pagina.totalElementos").value(0));
		guardarPeriodoDeOrden(linea, "PAUSADA", "2026-12-10T17:00:00Z", null);
		mvc.perform(get(ruta, orden).with(supervisor).param("lineaId", linea)
				.param("inicioProgramado", inicio).param("finProgramado", fin)).andExpect(status().isOk())
				.andExpect(jsonPath("$.estadoOrdenes").value("NO_VERIFICADO"))
				.andExpect(jsonPath("$.ordenesSinPeriodoVerificado").value(1));

		String previo = guardarPeriodoDeOrden(linea, "PROGRAMADA", "2026-12-10T17:30:00Z", "2026-12-10T18:30:00Z");
		String siguiente = guardarPeriodoDeOrden(linea, "EN_PRODUCCION", "2026-12-10T20:00:00Z", "2026-12-10T23:00:00Z");
		mvc.perform(get(ruta, orden).with(supervisor).param("lineaId", linea)
				.param("inicioProgramado", inicio).param("finProgramado", fin).param("size", "1")).andExpect(status().isOk())
				.andExpect(jsonPath("$.estadoOrdenes").value("CONFLICTOS"))
				.andExpect(jsonPath("$.ordenesSinPeriodoVerificado").value(1))
				.andExpect(jsonPath("$.pagina.totalElementos").value(2))
				.andExpect(jsonPath("$.conflictos[0].ordenId").value(previo))
				.andExpect(jsonPath("$.conflictos[0].inicioSolapamiento").value(inicio))
				.andExpect(jsonPath("$.conflictos[0].finSolapamiento").value("2026-12-10T18:30:00Z"));
		mvc.perform(get(ruta, orden).with(supervisor).param("lineaId", linea)
				.param("inicioProgramado", inicio).param("finProgramado", fin).param("size", "1").param("page", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.conflictos[0].ordenId").value(siguiente))
				.andExpect(jsonPath("$.conflictos[0].finSolapamiento").value(fin));
		mvc.perform(get(ruta, orden).with(ajeno).param("lineaId", linea)
				.param("inicioProgramado", inicio).param("finProgramado", fin)).andExpect(status().isNotFound());
		mvc.perform(get(ruta, orden).with(operador).param("lineaId", linea)
				.param("inicioProgramado", inicio).param("finProgramado", fin)).andExpect(status().isForbidden());
		mvc.perform(get(ruta, orden).with(supervisor).param("lineaId", linea)
				.param("inicioProgramado", fin).param("finProgramado", inicio)).andExpect(status().isBadRequest());
	}

	@Test
	void bloqueaMantenimientoAunqueHayaAlternativasYRegistraCuandoSeResuelve() throws Exception {
		var supervisor = user("operador");
		var ajeno = usuarioDeArea("supervisor-ajeno-confirmar-programacion", altaArea("Área ajena de confirmación"),
				"SUPERVISION_PRODUCCION");
		String linea = altaLineaPersonal("Línea para confirmar programación");
		String destino = altaLineaPersonal("Línea para reprogramar");
		String version = altaVersionParaOrden(true);
		String corte = altaOperacionProducto(version, "Corte para confirmación de programación", 1);
		altaRecursoParaCompatibilidad(corte, linea, null, supervisor);
		altaRecursoParaCompatibilidad(corte, destino, null, supervisor);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno nocturno de programación","inicio":"22:00","fin":"06:00"}
				""").path("id").asText();
		String inicio = "2026-12-15T06:00:00Z";
		String fin = "2026-12-15T11:00:00Z";
		String historial = "/api/v1/ordenes-produccion/{id}/programacion/historial";
		var propuesta = datosProgramacion(linea, turno, inicio, fin);
		UUID maquina = maquinaDeProgramacion(linea, "Cortadora principal");
		UUID alternativa = maquinaDeProgramacion(linea, "Cortadora alternativa");
		UUID ocupada = maquinaDeProgramacion(linea, "Cortadora en mantenimiento");
		maquinaDeProgramacion(linea, "Equipo sin compatibilidad con la operación");
		UUID inactiva = maquinaDeProgramacion(linea, "Cortadora inactiva");
		UUID otraLinea = maquinaDeProgramacion(destino, "Cortadora de otra línea");
		for (UUID equipo : List.of(maquina, alternativa, ocupada, inactiva, otraLinea)) {
			altaRecursoParaCompatibilidad(corte, null, equipo.toString(), supervisor);
		}
		jdbc.update("UPDATE maquinas SET activo = false WHERE id = ?", inactiva);
		guardarVentanaProgramacion(inactiva, inicio, fin, true, "PROGRAMADA");
		guardarVentanaProgramacion(otraLinea, inicio, fin, true, "PROGRAMADA");
		guardarVentanaProgramacion(alternativa, "2026-12-15T04:00:00Z", inicio, true, "PROGRAMADA");
		guardarVentanaProgramacion(alternativa, fin, "2026-12-15T12:00:00Z", true, "PROGRAMADA");
		guardarVentanaProgramacion(alternativa, inicio, fin, false, "PENDIENTE");
		String ruta = "/api/v1/ordenes-produccion/{id}/conflictos-programacion";
		mvc.perform(get(ruta, orden).with(supervisor).param("lineaId", linea)
				.param("inicioProgramado", inicio).param("finProgramado", fin))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estadoMantenimiento").value("SIN_CONFLICTOS"));
		enviarProgramacion(orden, propuesta, ajeno).andExpect(status().isNotFound());
		enviarProgramacion(orden, propuesta.deepCopy().put("inicioProgramado", "2026-12-15T10:00:00Z"), supervisor)
				.andExpect(status().isBadRequest());
		UUID incompleta = guardarVentanaProgramacion(maquina, inicio, null, true, "PROGRAMADA");
		enviarProgramacion(orden, propuesta, supervisor).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("Las ventanas de mantenimiento no se pudieron verificar."));
		jdbc.update("""
				UPDATE revisiones_preventivas SET inicio_indisponibilidad = '2026-12-15T05:00:00Z',
					fin_indisponibilidad = '2026-12-15T07:00:00Z' WHERE id = ?
				""", incompleta);
		UUID ventanaOcupada = guardarVentanaProgramacion(ocupada, inicio, fin, true, "PROGRAMADA");
		mvc.perform(get(ruta, orden).with(supervisor).param("lineaId", linea)
				.param("inicioProgramado", inicio).param("finProgramado", fin))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estadoMantenimiento").value("CONFLICTOS"))
				.andExpect(jsonPath("$.conflictosMantenimiento.length()").value(2))
				.andExpect(jsonPath("$.conflictosMantenimiento[0].maquinaId").value(maquina.toString()))
				.andExpect(jsonPath("$.conflictosMantenimiento[0].inicioSolapamiento").value(inicio))
				.andExpect(jsonPath("$.conflictosMantenimiento[0].finSolapamiento").value("2026-12-15T07:00:00Z"))
				.andExpect(jsonPath("$.alternativasMantenimiento.length()").value(1))
				.andExpect(jsonPath("$.alternativasMantenimiento[0].operacionId").value(corte))
				.andExpect(jsonPath("$.alternativasMantenimiento[0].maquinaId").value(alternativa.toString()));
		enviarProgramacion(orden, propuesta, supervisor).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("El período se solapa con una ventana de mantenimiento."));
		mvc.perform(get(historial, orden).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get(historial, orden).with(ajeno)).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}", orden).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("BORRADOR"))
				.andExpect(jsonPath("$.programadoPor").isEmpty());

		jdbc.update("""
				UPDATE revisiones_preventivas SET estado = 'COMPLETADA', resultado = 'Conforme',
					completada_en = now() WHERE id IN (?, ?)
				""", incompleta, ventanaOcupada);
		jdbc.update("UPDATE revisiones_preventivas SET ventana_confirmada = false WHERE maquina_id = ?", otraLinea);
		String producto = deserializar(mvc.perform(get("/api/v1/versiones-producto/{id}", version).with(supervisor))
				.andExpect(status().isOk())).path("productoId").asText();
		jdbc.update("UPDATE productos SET activo = false WHERE id = ?", UUID.fromString(producto));
		enviarProgramacion(orden, propuesta, supervisor).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("La versión debe pertenecer a un producto activo."));
		jdbc.update("UPDATE productos SET activo = true WHERE id = ?", UUID.fromString(producto));
		String autor = usuarios.findTop2ByReferenciaAutenticacion("operador").getFirst().getId().toString();
		var confirmada = deserializar(enviarProgramacion(orden, propuesta, supervisor).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PROGRAMADA")).andExpect(jsonPath("$.lineaId").value(linea))
				.andExpect(jsonPath("$.inicioProgramado").value(inicio))
				.andExpect(jsonPath("$.programadoPor").value(autor)).andExpect(jsonPath("$.programadoEn").isNotEmpty()));
		assertThat(deserializar(enviarProgramacion(orden, propuesta, supervisor).andExpect(status().isOk())))
				.isEqualTo(confirmada);
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", orden).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datosTrasladoOrden(destino)))
				.andExpect(status().isConflict());
		var cambio = propuesta.deepCopy().put("lineaId", destino)
				.put("programadoEnEsperado", confirmada.path("programadoEn").asText());
		enviarProgramacion(orden, cambio, supervisor).andExpect(status().isBadRequest());
		enviarProgramacion(orden, cambio.put("motivo", "Reorganización de la línea"), supervisor).andExpect(status().isOk())
				.andExpect(jsonPath("$.lineaId").value(destino));
		var desactualizada = propuesta.deepCopy().put("programadoEnEsperado", confirmada.path("programadoEn").asText())
				.put("motivo", "Cambio enviado desde una sesión desactualizada");
		enviarProgramacion(orden, desactualizada, supervisor).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("La programación cambió. Consulte la orden antes de volver a guardar."));
		mvc.perform(get(historial, orden).with(supervisor).param("sort", "ocurridoEn,desc"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
				.andExpect(jsonPath("$.content[0].tipo").value("ORDEN_REPROGRAMADA"))
				.andExpect(jsonPath("$.content[0].motivo").value("Reorganización de la línea"))
				.andExpect(jsonPath("$.content[0].detalle.anterior.lineaId").value(linea))
				.andExpect(jsonPath("$.content[0].detalle.nuevo.lineaId").value(destino))
				.andExpect(jsonPath("$.content[1].tipo").value("PROGRAMACION_CONFIRMADA"))
				.andExpect(jsonPath("$.content[1].estadoAnterior").value("BORRADOR"))
				.andExpect(jsonPath("$.content[1].responsableNombre").isNotEmpty())
				.andExpect(jsonPath("$.content[1].responsableId").value(autor));

		Instant ahora = Instant.now();
		Instant desde = Instant.parse(inicio).isBefore(ahora) ? Instant.parse(inicio) : ahora.minusSeconds(60);
		Instant hasta = Instant.parse(fin).isAfter(ahora) ? Instant.parse(fin).plusSeconds(1) : ahora.plusSeconds(60);
		mvc.perform(get("/api/v1/indicadores-operacion").with(supervisor).param("lineaId", destino)
				.param("desde", desde.toString()).param("hasta", hasta.toString()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.produccion[0].planificada.valor").value(12.5))
				.andExpect(jsonPath("$.produccion[0].real.cobertura").value("SIN_DATOS"));
	}

	@Test
	void serializaDosConfirmacionesEnLaMismaLineaYRevierteSiFallaElHistorial() throws Exception {
		var supervisor = user("operador");
		String linea = altaLineaPersonal("Línea para confirmar en paralelo");
		String version = altaVersionParaOrden(true);
		String otraVersion = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación para confirmar en paralelo", 1);
		String otraOperacion = altaOperacionProducto(otraVersion, "Otra operación para confirmar en paralelo", 1);
		altaRecursoParaCompatibilidad(operacion, linea, null, supervisor);
		altaRecursoParaCompatibilidad(otraOperacion, linea, null, supervisor);
		String primera = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String segunda = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, otraVersion), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno de confirmación en paralelo","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		var datos = datosProgramacion(linea, turno, "2026-12-16T10:00:00Z", "2026-12-16T18:00:00Z");
		CyclicBarrier barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var solicitudes = ejecutor.invokeAll(List.of(primera, segunda).stream()
					.<java.util.concurrent.Callable<Integer>>map(orden -> () -> {
						barrera.await(10, TimeUnit.SECONDS);
						return enviarProgramacion(orden, datos, user("operador")).andReturn().getResponse().getStatus();
					}).toList(), 15, TimeUnit.SECONDS);
			assertThat(List.of(solicitudes.get(0).get(), solicitudes.get(1).get())).containsExactlyInAnyOrder(200, 409);
		}
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM eventos_orden WHERE orden_id IN (?, ?)
				AND tipo = 'PROGRAMACION_CONFIRMADA'
				""", Long.class, UUID.fromString(primera), UUID.fromString(segunda))).isEqualTo(1);

		String fallida = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		jdbc.execute("""
				ALTER TABLE eventos_orden ADD CONSTRAINT prueba_rechazar_programacion
				CHECK (orden_id IS DISTINCT FROM '%s'::uuid) NOT VALID
				""".formatted(fallida));
		try {
			var siguiente = datosProgramacion(linea, turno, "2026-12-17T10:00:00Z", "2026-12-17T18:00:00Z");
			enviarProgramacion(fallida, siguiente, supervisor).andExpect(status().isBadRequest());
			mvc.perform(get("/api/v1/ordenes-produccion/{id}", fallida).with(supervisor))
					.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("BORRADOR"))
					.andExpect(jsonPath("$.lineaId").isEmpty());
		} finally {
			jdbc.execute("ALTER TABLE eventos_orden DROP CONSTRAINT prueba_rechazar_programacion");
		}
	}

	@Test
	void protegeLaOrdenVigenteAnteCambiosDeTurnoYVentanasPreventivas() throws Exception {
		var supervisor = user("operador");
		var mantenimiento = usuarioDeArea("qa-hu03-mantenimiento", areaPruebas, "RESPONSABLE_MANTENIMIENTO");
		var encargadoPersonal = usuarioDeArea("qa-hu03-personal", areaPruebas, "PERSONAL");
		String linea = altaLineaPersonal("Línea de programación protegida");
		String version = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación programación protegida", 1);
		altaRecursoParaCompatibilidad(operacion, linea, null, supervisor);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno protegido","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		String inicio = "2026-12-18T10:00:00Z";
		String fin = "2026-12-18T14:00:00Z";
		var propuesta = datosProgramacion(linea, turno, inicio, fin);
		var guardada = deserializar(enviarProgramacion(orden, propuesta, supervisor).andExpect(status().isOk()));

		mvc.perform(put("/api/v1/turnos/{id}", turno).with(encargadoPersonal).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"nombre":"Turno editado","inicio":"08:00","fin":"16:00"}
						""")).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/turnos/{id}", turno).with(encargadoPersonal)).andExpect(status().isOk())
				.andExpect(jsonPath("$.inicio").value("06:00:00"));
		mvc.perform(put("/api/v1/turnos/{id}", turno).with(encargadoPersonal).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"nombre":"Turno extendido","inicio":"06:00","fin":"16:00"}
						""")).andExpect(status().isOk());
		assertThat(deserializar(enviarProgramacion(orden, propuesta, supervisor).andExpect(status().isOk())))
				.isEqualTo(guardada);

		UUID maquina = maquinaDeProgramacion(linea, "Equipo preventivo de la línea protegida");
		UUID revision = guardarVentanaProgramacion(maquina, null, null, false, "PENDIENTE");
		enviarVentanaProgramacion(revision, inicio, fin, mantenimiento).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT ventana_confirmada FROM revisiones_preventivas WHERE id = ?",
				Boolean.class, revision)).isFalse();
		enviarVentanaProgramacion(revision, fin, "2026-12-18T15:00:00Z", mantenimiento).andExpect(status().isOk());
	}

	@Test
	void serializaConfirmacionDeOrdenYVentanaPreventivaDeLaMismaLinea() throws Exception {
		var supervisor = user("operador");
		var mantenimiento = usuarioDeArea("qa-hu03-mantenimiento-concurrente", areaPruebas, "RESPONSABLE_MANTENIMIENTO");
		String linea = altaLineaPersonal("Línea de programación y mantenimiento concurrentes");
		String version = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación para programación concurrente", 1);
		altaRecursoParaCompatibilidad(operacion, linea, null, supervisor);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno mantenimiento concurrente","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		UUID maquina = maquinaDeProgramacion(linea, "Equipo para programación concurrente");
		UUID revision = guardarVentanaProgramacion(maquina, null, null, false, "PENDIENTE");
		String inicio = "2026-12-19T10:00:00Z";
		String fin = "2026-12-19T14:00:00Z";
		var propuesta = datosProgramacion(linea, turno, inicio, fin);
		var barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var programacion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarProgramacion(orden, propuesta, supervisor).andReturn().getResponse().getStatus();
			});
			var ventana = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarVentanaProgramacion(revision, inicio, fin, mantenimiento).andReturn().getResponse().getStatus();
			});
			assertThat(new int[]{programacion.get(15, TimeUnit.SECONDS), ventana.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(200, 409);
		}
	}

	@Test
	void impideReactivarOTrasladarUnaMaquinaCuandoLaVentanaCruzaUnaOrdenConfirmada() throws Exception {
		var supervisor = user("operador");
		var mantenimiento = usuarioDeArea("maquinas-orden-confirmada", areaPruebas, "RESPONSABLE_MANTENIMIENTO");
		String destino = altaLineaPersonal("Línea con la orden confirmada");
		String origen = altaLineaPersonal("Línea de origen de la máquina");
		String version = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación de la orden confirmada", 1);
		altaRecursoParaCompatibilidad(operacion, destino, null, supervisor);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno de la orden confirmada","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		String inicio = "2026-12-18T10:00:00Z";
		String fin = "2026-12-18T14:00:00Z";
		enviarProgramacion(orden, datosProgramacion(destino, turno, inicio, fin), supervisor).andExpect(status().isOk());

		UUID inactiva = maquinaDeProgramacion(destino, "Equipo que se quiere reactivar");
		enviarCambioMaquina(inactiva, destino, false, mantenimiento).andExpect(status().isOk());
		UUID revisionInactiva = guardarVentanaProgramacion(inactiva, null, null, false, "PENDIENTE");
		enviarVentanaProgramacion(revisionInactiva, inicio, fin, mantenimiento).andExpect(status().isOk());
		enviarCambioMaquina(inactiva, destino, true, mantenimiento).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/maquinas/{id}", inactiva).with(mantenimiento))
				.andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(false));

		UUID activa = maquinaDeProgramacion(origen, "Equipo que se quiere trasladar");
		UUID revisionActiva = guardarVentanaProgramacion(activa, null, null, false, "PENDIENTE");
		enviarVentanaProgramacion(revisionActiva, inicio, fin, mantenimiento).andExpect(status().isOk());
		enviarCambioMaquina(activa, destino, null, mantenimiento).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/maquinas/{id}", activa).with(mantenimiento))
				.andExpect(status().isOk()).andExpect(jsonPath("$.lineaId").value(origen));
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/conflictos-programacion", orden).with(supervisor)
				.param("lineaId", destino).param("inicioProgramado", inicio).param("finProgramado", fin))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estadoMantenimiento").value("SIN_CONFLICTOS"));

		enviarVentanaProgramacion(revisionInactiva, fin, "2026-12-18T15:00:00Z", mantenimiento).andExpect(status().isOk());
		enviarCambioMaquina(inactiva, destino, true, mantenimiento)
				.andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(true));
		mvc.perform(post("/api/v1/revisiones-preventivas/{id}/completar", revisionActiva).with(mantenimiento).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"resultado":"Mantenimiento completado"}
						""")).andExpect(status().isOk());
		enviarCambioMaquina(activa, destino, null, mantenimiento)
				.andExpect(status().isOk()).andExpect(jsonPath("$.lineaId").value(destino));
	}

	@Test
	void serializaConfirmacionDeOrdenYReactivacionDeMaquinaConMantenimiento() throws Exception {
		var supervisor = user("operador");
		var mantenimiento = usuarioDeArea("reactivacion-concurrente", areaPruebas, "RESPONSABLE_MANTENIMIENTO");
		String linea = altaLineaPersonal("Línea de reactivación concurrente");
		String version = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación de reactivación concurrente", 1);
		altaRecursoParaCompatibilidad(operacion, linea, null, supervisor);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno de reactivación concurrente","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		String inicio = "2026-12-19T10:00:00Z";
		String fin = "2026-12-19T14:00:00Z";
		UUID maquina = maquinaDeProgramacion(linea, "Equipo para reactivación concurrente");
		enviarCambioMaquina(maquina, linea, false, mantenimiento).andExpect(status().isOk());
		guardarVentanaProgramacion(maquina, inicio, fin, true, "PROGRAMADA");
		var propuesta = datosProgramacion(linea, turno, inicio, fin);
		var barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var programacion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarProgramacion(orden, propuesta, supervisor).andReturn().getResponse().getStatus();
			});
			var reactivacion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarCambioMaquina(maquina, linea, true, mantenimiento).andReturn().getResponse().getStatus();
			});
			assertThat(new int[]{programacion.get(15, TimeUnit.SECONDS), reactivacion.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(200, 409);
		}
	}

	private ResultActions enviarCambioMaquina(UUID maquina, String linea, Boolean activo,
			RequestPostProcessor mantenimiento) throws Exception {
		var datos = jsonMapper.createObjectNode().put("codigo", "PROG-" + maquina).put("lineaId", linea);
		if (activo != null) {
			datos.put("activo", activo);
		}
		return mvc.perform(put("/api/v1/maquinas/{id}", maquina).with(mantenimiento).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datos.toString()));
	}

	@Test
	void conservaCoberturaAlDesactivarOTrasladarLaUnicaMaquinaDeUnaOrdenVigente() throws Exception {
		var supervisor = user("operador");
		var mantenimiento = usuarioDeArea("maquina-unica-orden-vigente", areaPruebas, "RESPONSABLE_MANTENIMIENTO");
		String origen = altaLineaPersonal("Línea con una sola máquina compatible");
		String destino = altaLineaPersonal("Destino del equipo compatible");
		String version = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación cubierta por una máquina", 1);
		UUID maquina = maquinaDeProgramacion(origen, "Única máquina compatible de origen");
		altaRecursoParaCompatibilidad(operacion, null, maquina.toString(), supervisor);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno con una sola máquina","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		enviarProgramacion(orden, datosProgramacion(origen, turno, "2026-12-23T10:00:00Z", "2026-12-23T14:00:00Z"), supervisor)
				.andExpect(status().isOk());

		enviarCambioMaquina(maquina, origen, false, mantenimiento).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("sin cobertura")));
		enviarCambioMaquina(maquina, destino, null, mantenimiento).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("sin cobertura")));
		mvc.perform(get("/api/v1/maquinas/{id}", maquina).with(mantenimiento))
				.andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(true))
				.andExpect(jsonPath("$.lineaId").value(origen));

		altaRecursoParaCompatibilidad(operacion, origen, null, supervisor);
		enviarCambioMaquina(maquina, origen, false, mantenimiento).andExpect(status().isOk());
		enviarCambioMaquina(maquina, origen, true, mantenimiento).andExpect(status().isOk());
		enviarCambioMaquina(maquina, destino, null, mantenimiento)
				.andExpect(status().isOk()).andExpect(jsonPath("$.lineaId").value(destino));
		mvc.perform(put("/api/v1/lineas/{id}", origen).with(mantenimiento).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"areaId":"%s","nombre":"Línea de origen","activo":false}
						""".formatted(areaPruebas))).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(containsString("sin cobertura")));
		mvc.perform(get("/api/v1/lineas/{id}", origen).with(mantenimiento))
				.andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(true));
		String operacionNueva = """
				{"versionId":"%s","nombre":"Operación adicional sin cobertura","secuencia":2}
				""".formatted(version);
		enviarAlta("operaciones-producto", operacionNueva, supervisor).andExpect(status().isConflict());
		String otraVersion = altaVersionParaOrden(true);
		String operacionTrasladable = altaOperacionProducto(otraVersion, "Operación en una versión sin órdenes", 1);
		mvc.perform(put("/api/v1/operaciones-producto/{id}", operacionTrasladable).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(operacionNueva)).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/operaciones-producto/{id}", operacionTrasladable).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.versionId").value(otraVersion));
	}

	@Test
	void serializaLaConfirmacionYLaDesactivacionDeLaUnicaMaquinaCompatible() throws Exception {
		var supervisor = user("operador");
		var mantenimiento = usuarioDeArea("desactivacion-cobertura-concurrente", areaPruebas, "RESPONSABLE_MANTENIMIENTO");
		String linea = altaLineaPersonal("Línea de desactivación concurrente");
		UUID maquina = maquinaDeProgramacion(linea, "Máquina de desactivación concurrente");
		String version = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación de desactivación concurrente", 1);
		altaRecursoParaCompatibilidad(operacion, null, maquina.toString(), supervisor);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno de desactivación concurrente","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		var propuesta = datosProgramacion(linea, turno, "2026-12-24T10:00:00Z", "2026-12-24T14:00:00Z");
		var barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var programacion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarProgramacion(orden, propuesta, supervisor).andReturn().getResponse().getStatus();
			});
			var desactivacion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarCambioMaquina(maquina, linea, false, mantenimiento).andReturn().getResponse().getStatus();
			});
			assertThat(new int[]{programacion.get(15, TimeUnit.SECONDS), desactivacion.get(15, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(200, 409);
		}
	}

	@Test
	void editaLaVersionYCreaUnRecursoConElMismoOrdenDeBloqueos() throws Exception {
		var catalogo = user("operador");
		var recursos = usuarioDeArea("supervisor-recurso-en-edicion-de-catalogo", areaPruebas, "SUPERVISION_PRODUCCION");
		String linea = altaLineaPersonal("Línea para verificar el orden de los bloqueos");
		String versionOrigen = altaVersionParaOrden(true);
		String versionDestino = altaVersionParaOrden(true);
		String operacionEstable = altaOperacionProducto(versionOrigen, "Operación que conserva la cobertura", 1);
		String operacionMovida = altaOperacionProducto(versionOrigen, "Operación que cambia de versión", 2);
		altaRecursoParaCompatibilidad(operacionEstable, linea, null, catalogo);
		altaRecursoParaCompatibilidad(operacionMovida, linea, null, catalogo);
		UUID maquina = maquinaDeProgramacion(linea, "Máquina para el recurso nuevo");
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, versionOrigen), catalogo).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno para verificar el orden de bloqueos","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		enviarProgramacion(orden, datosProgramacion(linea, turno, "2026-12-27T10:00:00Z", "2026-12-27T14:00:00Z"), catalogo)
				.andExpect(status().isOk());

		try (var ejecutor = Executors.newFixedThreadPool(2); var conexion = jdbc.getDataSource().getConnection()) {
			conexion.setAutoCommit(false);
			int bloqueador;
			try (var sentencia = conexion.prepareStatement("SELECT pg_backend_pid() FROM lineas WHERE id = ? FOR UPDATE")) {
				sentencia.setObject(1, UUID.fromString(linea));
				try (var filas = sentencia.executeQuery()) {
					assertThat(filas.next()).isTrue();
					bloqueador = filas.getInt(1);
				}
			}
			try {
				var edicion = ejecutor.submit(() -> mvc.perform(put("/api/v1/operaciones-producto/{id}", operacionMovida)
						.with(catalogo).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
								{"versionId":"%s","nombre":"Operación trasladada","secuencia":1}
								""".formatted(versionDestino))).andReturn().getResponse().getStatus());
				int pidEdicion = esperarBloqueoPostgresql(bloqueador, "lineas");
				var alta = ejecutor.submit(() -> enviarAlta("recursos-compatibles", """
						{"operacionId":"%s","maquinaId":"%s"}
						""".formatted(operacionMovida, maquina), recursos).andReturn().getResponse().getStatus());
				// Mientras el catálogo espera la línea, el alta debe esperar la operación que ya tiene bloqueada.
				esperarBloqueoPostgresql(pidEdicion, "operaciones_producto");
				conexion.rollback();
				assertThat(edicion.get(10, TimeUnit.SECONDS)).isEqualTo(200);
				assertThat(alta.get(10, TimeUnit.SECONDS)).isEqualTo(201);
			} finally {
				conexion.rollback();
			}
		}
		mvc.perform(get("/api/v1/ordenes-produccion/{id}", orden).with(catalogo))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PROGRAMADA"))
				.andExpect(jsonPath("$.lineaId").value(linea));
	}

	private int esperarBloqueoPostgresql(int bloqueador, String tabla) throws InterruptedException {
		long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (System.nanoTime() < limite) {
			var procesos = jdbc.queryForList("""
					SELECT pid FROM pg_stat_activity
					WHERE datname = current_database() AND ? = ANY(pg_blocking_pids(pid)) AND query ILIKE ?
					""", Integer.class, bloqueador, "%" + tabla + "%");
			if (!procesos.isEmpty()) return procesos.getFirst();
			Thread.sleep(25);
		}
		throw new AssertionError("No apareció la espera de bloqueo esperada sobre " + tabla);
	}

	@Test
	void serializaLaConfirmacionYElAltaDeUnaOperacionRequeridaPorLaVersion() throws Exception {
		var supervisor = user("operador");
		String linea = altaLineaPersonal("Línea de catálogo concurrente");
		String version = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación cubierta antes de confirmar", 1);
		altaRecursoParaCompatibilidad(operacion, linea, null, supervisor);
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno de catálogo concurrente","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		var propuesta = datosProgramacion(linea, turno, "2026-12-26T10:00:00Z", "2026-12-26T14:00:00Z");
		String datosOperacion = """
				{"versionId":"%s","nombre":"Operación sin cobertura durante la confirmación","secuencia":2}
				""".formatted(version);
		var barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var programacion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarProgramacion(orden, propuesta, supervisor).andReturn().getResponse().getStatus();
			});
			var altaOperacion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarAlta("operaciones-producto", datosOperacion, supervisor).andReturn().getResponse().getStatus();
			});
			assertThat(List.of(programacion.get(15, TimeUnit.SECONDS), altaOperacion.get(15, TimeUnit.SECONDS)))
					.isIn(List.of(200, 409), List.of(409, 201));
		}
	}

	@Test
	void protegeElUltimoRecursoCompatiblePorMaquinaDeUnaOrdenConfirmada() throws Exception {
		var supervisor = user("operador");
		String linea = altaLineaPersonal("Línea con cobertura que se debe proteger");
		String destino = altaLineaPersonal("Línea alternativa para trasladar cobertura");
		String version = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación con cobertura redundante", 1);
		UUID maquina = maquinaDeProgramacion(linea, "Máquina con cobertura de respaldo");
		String directo = altaComo("recursos-compatibles", """
				{"operacionId":"%s","lineaId":"%s"}
				""".formatted(operacion, linea), supervisor).path("id").asText();
		String porMaquina = altaComo("recursos-compatibles", """
				{"operacionId":"%s","maquinaId":"%s"}
				""".formatted(operacion, maquina), supervisor).path("id").asText();
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno con cobertura protegida","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		enviarProgramacion(orden, datosProgramacion(linea, turno, "2026-12-21T10:00:00Z", "2026-12-21T14:00:00Z"), supervisor)
				.andExpect(status().isOk());

		String ruta = "/api/v1/recursos-compatibles/{id}";
		mvc.perform(delete(ruta, directo).with(supervisor).with(csrf())).andExpect(status().isNoContent());
		mvc.perform(delete(ruta, porMaquina).with(supervisor).with(csrf())).andExpect(status().isConflict());
		mvc.perform(put(ruta, porMaquina).with(supervisor).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"lineaId":"%s"}
						""".formatted(destino))).andExpect(status().isConflict());
		mvc.perform(get(ruta, porMaquina).with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.maquinaId").value(maquina.toString()));
	}

	@Test
	void serializaLaConfirmacionYLaEliminacionDelUltimoRecursoCompatible() throws Exception {
		var supervisor = user("operador");
		String linea = altaLineaPersonal("Línea de cobertura concurrente");
		String version = altaVersionParaOrden(true);
		String operacion = altaOperacionProducto(version, "Operación de cobertura concurrente", 1);
		String recurso = altaComo("recursos-compatibles", """
				{"operacionId":"%s","lineaId":"%s"}
				""".formatted(operacion, linea), supervisor).path("id").asText();
		String orden = altaComo("ordenes-produccion", datosAltaOrden(areaPruebas, version), supervisor).path("id").asText();
		String turno = alta("turnos", """
				{"nombre":"Turno de cobertura concurrente","inicio":"06:00","fin":"14:00"}
				""").path("id").asText();
		var propuesta = datosProgramacion(linea, turno, "2026-12-21T10:00:00Z", "2026-12-21T14:00:00Z");
		var barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var programacion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarProgramacion(orden, propuesta, supervisor).andReturn().getResponse().getStatus();
			});
			var eliminacion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return mvc.perform(delete("/api/v1/recursos-compatibles/{id}", recurso).with(supervisor).with(csrf()))
						.andReturn().getResponse().getStatus();
			});
			assertThat(List.of(programacion.get(15, TimeUnit.SECONDS), eliminacion.get(15, TimeUnit.SECONDS)))
					.isIn(List.of(200, 409), List.of(409, 204));
		}
	}

	@Test
	void resuelveLasHorasLocalesConLaZonaConfiguradaParaProgramacion() throws Exception {
		var supervisor = user("operador");
		String ruta = "/api/v1/ordenes-produccion/programacion";
		mvc.perform(get(ruta + "/zona-horaria").with(supervisor)).andExpect(status().isOk())
				.andExpect(jsonPath("$.zonaHoraria").value("America/La_Paz"));
		mvc.perform(get(ruta + "/periodo").with(supervisor)
				.param("inicio", "2026-12-19T22:00").param("fin", "2026-12-20T06:00"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.inicioProgramado").value("2026-12-20T02:00:00Z"))
				.andExpect(jsonPath("$.finProgramado").value("2026-12-20T10:00:00Z"));
		mvc.perform(get(ruta + "/periodo").with(supervisor)
				.param("inicio", "2026-12-19T22:00").param("fin", "2026-12-19T21:00"))
				.andExpect(status().isBadRequest());
		mvc.perform(get(ruta + "/periodo").with(supervisor)
				.param("inicioInstante", "2026-12-20T02:00:00.123456Z").param("finInstante", "2026-12-20T10:00:00.654321Z"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.inicioProgramado").value("2026-12-20T02:00:00.123456Z"))
				.andExpect(jsonPath("$.finProgramado").value("2026-12-20T10:00:00.654321Z"));
		mvc.perform(get(ruta + "/periodo").with(supervisor)
				.param("inicio", "2026-12-19T22:01").param("finInstante", "2026-12-20T10:00:00.654321Z"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.inicioProgramado").value("2026-12-20T02:01:00Z"))
				.andExpect(jsonPath("$.finProgramado").value("2026-12-20T10:00:00.654321Z"));
		mvc.perform(get(ruta + "/periodo").with(supervisor)
				.param("inicio", "2026-12-19T22:01").param("inicioInstante", "2026-12-20T02:00:00.123456Z")
				.param("fin", "2026-12-20T06:00"))
				.andExpect(status().isBadRequest());
	}

	private ResultActions enviarVentanaProgramacion(UUID revision, String inicio, String fin,
			RequestPostProcessor mantenimiento) throws Exception {
		return mvc.perform(put("/api/v1/revisiones-preventivas/{id}/ventana", revision).with(mantenimiento).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(jsonMapper.createObjectNode()
						.put("inicioIndisponibilidad", inicio).put("finIndisponibilidad", fin).toString()));
	}

	private ObjectNode datosProgramacion(String linea, String turno, String inicio, String fin) {
		return jsonMapper.createObjectNode().put("lineaId", linea).put("turnoId", turno)
				.put("inicioProgramado", inicio).put("finProgramado", fin);
	}

	private UUID maquinaDeProgramacion(String linea, String nombre) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO maquinas (id, codigo, nombre, linea_id, activo) VALUES (?, ?, ?, ?, true)",
				id, "PROG-" + id, nombre, UUID.fromString(linea));
		return id;
	}

	private UUID guardarVentanaProgramacion(UUID maquina, String inicio, String fin, boolean confirmada, String estado) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO revisiones_preventivas (id, maquina_id, inicio_indisponibilidad,
					fin_indisponibilidad, ventana_confirmada, estado)
				VALUES (?, ?, CAST(? AS timestamptz), CAST(? AS timestamptz), ?, ?)
				""", id, maquina, inicio, fin, confirmada, estado);
		return id;
	}

	private ResultActions enviarProgramacion(String orden, ObjectNode datos, RequestPostProcessor supervisor) throws Exception {
		return mvc.perform(put("/api/v1/ordenes-produccion/{id}/programacion", orden).with(supervisor).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datos.toString()));
	}

	private String guardarPeriodoDeOrden(String linea, String estado, String inicio, String fin) {
		String orden = guardarOrdenProgramada(linea);
		jdbc.update("""
				UPDATE ordenes_produccion SET estado = ?, inicio_programado = CAST(? AS timestamptz),
					fin_programado = CAST(? AS timestamptz) WHERE id = ?
				""", estado, inicio, fin, UUID.fromString(orden));
		return orden;
	}

	@Test
	void registraPlanesPreventivosSoloConCondicionValidaYActividades() throws Exception {
		String area = altaArea("Área planes preventivos");
		String areaAjena = altaArea("Área ajena planes preventivos");
		String identidadResponsable = "preventivo-plan-resp-" + UUID.randomUUID();
		String responsableId = altaUsuario(identidadResponsable, area, true);
		asignarRol(responsableId, "RESPONSABLE_MANTENIMIENTO");
		var responsable = user(identidadResponsable);
		var operacion = usuarioDeArea("preventivo-plan-operacion-" + UUID.randomUUID(), area, "OPERACION");
		var ajeno = usuarioDeArea("preventivo-plan-ajeno-" + UUID.randomUUID(), areaAjena, "MANTENIMIENTO");

		String linea = altaComo("lineas", """
				{"nombre":"Línea planes preventivos","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo planes preventivos","lineaId":"%s","activo":true}
				""".formatted("PREV-PLAN-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		String ruta = "/api/v1/planes-preventivos";

		mvc.perform(post(ruta).with(operacion).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"maquinaId":"%s","tipoVencimiento":"FECHA","fechaBase":"2026-01-01T00:00:00Z",
						 "frecuenciaTiempo":"1 day","actividades":"Inspección"}
						""".formatted(maquina)))
				.andExpect(status().isForbidden());
		mvc.perform(post(ruta).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"maquinaId":"%s","tipoVencimiento":"FECHA","fechaBase":"2026-01-01T00:00:00Z",
						 "actividades":"Inspección"}
						""".formatted(maquina)))
				.andExpect(status().isBadRequest());
		mvc.perform(post(ruta).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"maquinaId":"%s","tipoVencimiento":"FECHA","fechaBase":"2026-01-01T00:00:00Z",
						 "frecuenciaTiempo":"-1 day","actividades":"Inspección"}
						""".formatted(maquina)))
				.andExpect(status().isBadRequest());
		mvc.perform(post(ruta).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"maquinaId":"%s","tipoVencimiento":"CONTADOR","contador":"horas","frecuenciaUso":0,
						 "lecturaBase":0,"actividades":"Cambio"}
						""".formatted(maquina)))
				.andExpect(status().isBadRequest());
		mvc.perform(post(ruta).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"maquinaId":"%s","tipoVencimiento":"OTRO","actividades":"Inspección"}
						""".formatted(maquina)))
				.andExpect(status().isBadRequest());

		String fecha = mvc.perform(post(ruta).with(responsable).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"maquinaId":"%s","tipoVencimiento":" fecha ","fechaBase":"2026-01-01T00:00:00Z",
						 "frecuenciaTiempo":"1 month","actividades":" Inspección mensual "}
						""".formatted(maquina)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.tipoVencimiento").value("FECHA"))
				.andExpect(jsonPath("$.activo").value(true))
				.andExpect(jsonPath("$.actividades").value("Inspección mensual"))
				.andExpect(jsonPath("$.frecuenciaTiempo").isNotEmpty())
				.andReturn().getResponse().getContentAsString();
		String planId = jsonMapper.readTree(fecha).path("id").asText();
		mvc.perform(post(ruta).with(responsable).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"maquinaId":"%s","tipoVencimiento":"CONTADOR","contador":"horas","frecuenciaUso":120,
						 "lecturaBase":10,"actividades":"Cambio por horas","activo":true}
						""".formatted(maquina)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.tipoVencimiento").value("CONTADOR"))
				.andExpect(jsonPath("$.contador").value("horas"));

		mvc.perform(put(ruta + "/{id}", planId).with(responsable).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"maquinaId":"%s","tipoVencimiento":"FECHA","fechaBase":"2026-02-01T00:00:00Z",
						 "frecuenciaTiempo":"15 days","actividades":"Inspección quincenal"}
						""".formatted(maquina)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.actividades").value("Inspección quincenal"))
				.andExpect(jsonPath("$.activo").value(true));

		mvc.perform(get(ruta).with(responsable))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(2));
		mvc.perform(get(ruta).with(ajeno))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(0));
	}

	@Test
	void evaluaPlanesPreventivosSinDuplicarYReportaLecturasFaltantes() throws Exception {
		String area = altaArea("Área evaluación preventiva");
		String areaAjena = altaArea("Área ajena evaluación preventiva");
		String identidadResponsable = "preventivo-eval-resp-" + UUID.randomUUID();
		String responsableId = altaUsuario(identidadResponsable, area, true);
		asignarRol(responsableId, "RESPONSABLE_MANTENIMIENTO");
		var responsable = user(identidadResponsable);
		var tecnico = usuarioDeArea("preventivo-eval-tec-" + UUID.randomUUID(), area, "MANTENIMIENTO");
		var ajeno = usuarioDeArea("preventivo-eval-ajeno-" + UUID.randomUUID(), areaAjena, "MANTENIMIENTO");

		String linea = altaComo("lineas", """
				{"nombre":"Línea evaluación preventiva","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo evaluación preventiva","lineaId":"%s","activo":true}
				""".formatted("PREV-EVAL-" + UUID.randomUUID(), linea), responsable).path("id").asText();

		String planFecha = altaComo("planes-preventivos", """
				{"maquinaId":"%s","tipoVencimiento":"FECHA","frecuenciaTiempo":"1 day","fechaBase":"%s",
				 "actividades":"Inspección diaria de fecha","activo":true}
				""".formatted(maquina, Instant.now().minus(3, ChronoUnit.DAYS)), responsable).path("id").asText();
		String planContador = altaComo("planes-preventivos", """
				{"maquinaId":"%s","tipoVencimiento":"CONTADOR","contador":"horas","frecuenciaUso":100,
				 "lecturaBase":0,"actividades":"Cambio por horas","activo":true}
				""".formatted(maquina), responsable).path("id").asText();
		altaComo("planes-preventivos", """
				{"maquinaId":"%s","tipoVencimiento":"CONTADOR","contador":"ciclos","frecuenciaUso":50,
				 "lecturaBase":0,"actividades":"Cambio por ciclos","activo":true}
				""".formatted(maquina), responsable);
		altaComo("lecturas-contadores", """
				{"maquinaId":"%s","contador":"horas","valor":250,"unidad":"h","fuente":"manual","leidoEn":"%s"}
				""".formatted(maquina, Instant.now()), responsable);

		String ruta = "/api/v1/revisiones-preventivas";
		String evaluacion = mvc.perform(post(ruta + "/evaluar").with(tecnico).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.generadas").value(2))
				.andExpect(jsonPath("$.existentes").value(0))
				.andExpect(jsonPath("$.noVerificables.length()").value(1))
				.andExpect(jsonPath("$.noVerificables[0].contador").value("ciclos"))
				.andExpect(jsonPath("$.noVerificables[0].motivo", containsString("no se pudo verificar")))
				.andReturn().getResponse().getContentAsString();
		JsonNode revisiones = jsonMapper.readTree(evaluacion).path("revisiones");
		JsonNode revisionFecha = StreamSupport.stream(revisiones.spliterator(), false)
				.filter(r -> r.path("planId").asText().equals(planFecha)).findFirst().orElseThrow();
		assertThat(revisionFecha.path("estado").asText()).isEqualTo("PENDIENTE");
		assertThat(revisionFecha.path("claveVencimiento").asText()).startsWith("FECHA:");
		assertThat(revisionFecha.path("vencimientoEn").asText()).isNotEmpty();
		JsonNode revisionContador = StreamSupport.stream(revisiones.spliterator(), false)
				.filter(r -> r.path("planId").asText().equals(planContador)).findFirst().orElseThrow();
		assertThat(revisionContador.path("claveVencimiento").asText()).isEqualTo("CONTADOR:200");
		assertThat(revisionContador.path("lecturaObjetivo").decimalValue()).isEqualByComparingTo("200");

		mvc.perform(post(ruta + "/evaluar").with(tecnico).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.generadas").value(0))
				.andExpect(jsonPath("$.existentes").value(2));
		mvc.perform(get(ruta).param("estado", "PENDIENTE").param("maquinaId", maquina).with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(2));
		mvc.perform(get(ruta).param("estado", "DESCONOCIDO").with(tecnico))
				.andExpect(status().isBadRequest());

		mvc.perform(post(ruta + "/evaluar").with(ajeno).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.generadas").value(0));
		mvc.perform(get(ruta).with(ajeno))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(0));

		String revisionContadorId = revisionContador.path("id").asText();
		mvc.perform(post(ruta + "/{id}/completar", revisionContadorId).with(responsable).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"resultado":"Cambio de aceite por horas"}
						"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("COMPLETADA"))
				.andExpect(jsonPath("$.resultado").value("Cambio de aceite por horas"))
				.andExpect(jsonPath("$.completadaEn").isNotEmpty())
				.andExpect(jsonPath("$.responsableId").value(responsableId));

		altaComo("lecturas-contadores", """
				{"maquinaId":"%s","contador":"horas","valor":310,"unidad":"h","fuente":"manual","leidoEn":"%s"}
				""".formatted(maquina, Instant.now().plusSeconds(1)), responsable);
		String nuevaEvaluacion = mvc.perform(post(ruta + "/evaluar").with(tecnico).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.generadas").value(1))
				.andReturn().getResponse().getContentAsString();
		JsonNode nueva = jsonMapper.readTree(nuevaEvaluacion).path("revisiones").get(0);
		assertThat(nueva.path("planId").asText()).isEqualTo(planContador);
		assertThat(nueva.path("claveVencimiento").asText()).isEqualTo("CONTADOR:300");
		assertThat(nueva.path("estado").asText()).isEqualTo("PENDIENTE");

		mvc.perform(post(ruta + "/evaluar").with(tecnico).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.noVerificables.length()").value(1));
	}

	@Test
	void reasignaPlanPorContadorYGeneraRevisionIndependientePorMaquina() throws Exception {
		String area = altaArea("Área contador reasignado");
		String identidadResponsable = "preventivo-reasigna-resp-" + UUID.randomUUID();
		String responsableId = altaUsuario(identidadResponsable, area, true);
		asignarRol(responsableId, "RESPONSABLE_MANTENIMIENTO");
		var responsable = user(identidadResponsable);
		var tecnico = usuarioDeArea("preventivo-reasigna-tec-" + UUID.randomUUID(), area, "MANTENIMIENTO");

		String linea = altaComo("lineas", """
				{"nombre":"Línea contador reasignado","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String maquinaA = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo A","lineaId":"%s","activo":true}
				""".formatted("PREV-REASIGNA-A-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		String maquinaB = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo B","lineaId":"%s","activo":true}
				""".formatted("PREV-REASIGNA-B-" + UUID.randomUUID(), linea), responsable).path("id").asText();

		String plan = altaComo("planes-preventivos", """
				{"maquinaId":"%s","tipoVencimiento":"CONTADOR","contador":"horas","frecuenciaUso":100,
				 "lecturaBase":0,"actividades":"Cambio por horas","activo":true}
				""".formatted(maquinaA), responsable).path("id").asText();
		for (String maquina : new String[]{maquinaA, maquinaB}) {
			altaComo("lecturas-contadores", """
					{"maquinaId":"%s","contador":"horas","valor":100,"unidad":"h","fuente":"manual","leidoEn":"%s"}
					""".formatted(maquina, Instant.now()), responsable);
		}

		String ruta = "/api/v1/revisiones-preventivas";
		String primera = mvc.perform(post(ruta + "/evaluar").with(tecnico).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.generadas").value(1))
				.andExpect(jsonPath("$.existentes").value(0))
				.andExpect(jsonPath("$.revisiones[0].maquinaId").value(maquinaA))
				.andExpect(jsonPath("$.revisiones[0].claveVencimiento").value("CONTADOR:100"))
				.andReturn().getResponse().getContentAsString();
		String revisionA = jsonMapper.readTree(primera).path("revisiones").get(0).path("id").asText();

		mvc.perform(put("/api/v1/planes-preventivos/{id}", plan).with(responsable).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"maquinaId":"%s","tipoVencimiento":"CONTADOR","contador":"horas","frecuenciaUso":100,
						 "lecturaBase":0,"actividades":"Cambio por horas","activo":true}
						""".formatted(maquinaB)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.maquinaId").value(maquinaB));

		String segunda = mvc.perform(post(ruta + "/evaluar").with(tecnico).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.generadas").value(1))
				.andExpect(jsonPath("$.existentes").value(0))
				.andExpect(jsonPath("$.revisiones[0].planId").value(plan))
				.andExpect(jsonPath("$.revisiones[0].maquinaId").value(maquinaB))
				.andExpect(jsonPath("$.revisiones[0].claveVencimiento").value("CONTADOR:100"))
				.andReturn().getResponse().getContentAsString();
		String revisionB = jsonMapper.readTree(segunda).path("revisiones").get(0).path("id").asText();
		assertThat(revisionB).isNotEqualTo(revisionA);

		mvc.perform(post(ruta + "/{id}/completar", revisionA).with(responsable).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"resultado":"Revisión completada en A"}
						"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("COMPLETADA"));
		mvc.perform(post(ruta + "/evaluar").with(tecnico).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.generadas").value(0))
				.andExpect(jsonPath("$.existentes").value(1));

		mvc.perform(get("/api/v1/maquinas/{id}/antecedentes/revisiones-preventivas", maquinaA).with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(revisionA))
				.andExpect(jsonPath("$.content[0].estado").value("COMPLETADA"));
		mvc.perform(get("/api/v1/maquinas/{id}/antecedentes/revisiones-preventivas", maquinaB).with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(revisionB))
				.andExpect(jsonPath("$.content[0].estado").value("PENDIENTE"));
		mvc.perform(get(ruta).param("maquinaId", maquinaA).with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1));
		mvc.perform(get(ruta).param("maquinaId", maquinaB).with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1));
	}

	@Test
	void registraVentanasVisiblesParaProduccionYConservaRevisionesCompletadas() throws Exception {
		String area = altaArea("Área ventanas preventivas");
		String areaAjena = altaArea("Área ajena ventanas preventivas");
		String identidadResponsable = "preventivo-ventana-resp-" + UUID.randomUUID();
		String responsableId = altaUsuario(identidadResponsable, area, true);
		asignarRol(responsableId, "RESPONSABLE_MANTENIMIENTO");
		var responsable = user(identidadResponsable);
		var tecnico = usuarioDeArea("preventivo-ventana-tec-" + UUID.randomUUID(), area, "MANTENIMIENTO");
		var produccion = usuarioDeArea("preventivo-ventana-prod-" + UUID.randomUUID(), area, "SUPERVISION_PRODUCCION");
		var produccionAjena = usuarioDeArea("preventivo-ventana-ajena-" + UUID.randomUUID(), areaAjena,
				"SUPERVISION_PRODUCCION");

		String linea = altaComo("lineas", """
				{"nombre":"Línea ventanas preventivas","areaId":"%s","activo":true}
				""".formatted(area), responsable).path("id").asText();
		String maquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo ventanas preventivas","lineaId":"%s","activo":true}
				""".formatted("PREV-VEN-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		String otraMaquina = altaComo("maquinas", """
				{"codigo":"%s","nombre":"Equipo reasignado","lineaId":"%s","activo":true}
				""".formatted("PREV-VEN-OTRA-" + UUID.randomUUID(), linea), responsable).path("id").asText();
		String planId = altaComo("planes-preventivos", """
				{"maquinaId":"%s","tipoVencimiento":"FECHA","frecuenciaTiempo":"7 days","fechaBase":"%s",
				 "actividades":"Revisión semanal","activo":true}
				""".formatted(maquina, Instant.now().minus(8, ChronoUnit.DAYS)), responsable).path("id").asText();

		String ruta = "/api/v1/revisiones-preventivas";
		String evaluacion = mvc.perform(post(ruta + "/evaluar").with(tecnico).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.generadas").value(1))
				.andReturn().getResponse().getContentAsString();
		String revisionId = jsonMapper.readTree(evaluacion).path("revisiones").get(0).path("id").asText();

		Instant inicio = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
		Instant fin = inicio.plus(2, ChronoUnit.HOURS);
		mvc.perform(put(ruta + "/{id}/ventana", revisionId).with(responsable).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"inicioIndisponibilidad":"%s","finIndisponibilidad":"%s"}
						""".formatted(inicio, fin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("PROGRAMADA"))
				.andExpect(jsonPath("$.ventanaConfirmada").value(true))
				.andExpect(jsonPath("$.inicioIndisponibilidad").value(inicio.toString()))
				.andExpect(jsonPath("$.finIndisponibilidad").value(fin.toString()));

		Instant desde = Instant.now();
		Instant hasta = inicio.plus(7, ChronoUnit.DAYS);
		mvc.perform(get(ruta + "/ventanas").param("desde", desde.toString()).param("hasta", hasta.toString())
				.with(produccion))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].revisionId").value(revisionId))
				.andExpect(jsonPath("$[0].maquinaId").value(maquina))
				.andExpect(jsonPath("$[0].actividades").value("Revisión semanal"));
		mvc.perform(get(ruta + "/ventanas").param("desde", desde.toString()).param("hasta", hasta.toString())
				.with(produccionAjena))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));
		mvc.perform(get(ruta + "/ventanas").param("desde", desde.toString()).param("hasta", hasta.toString()))
				.andExpect(status().isUnauthorized());

		mvc.perform(post(ruta + "/{id}/completar", revisionId).with(tecnico).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"resultado":"Revisión semanal completada"}
						"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("COMPLETADA"))
				.andExpect(jsonPath("$.resultado").value("Revisión semanal completada"))
				.andExpect(jsonPath("$.completadaEn").isNotEmpty());
		mvc.perform(post(ruta + "/{id}/completar", revisionId).with(tecnico).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"resultado":"Intento duplicado"}
						"""))
				.andExpect(status().isConflict());
		mvc.perform(put(ruta + "/{id}/ventana", revisionId).with(responsable).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"inicioIndisponibilidad":"%s","finIndisponibilidad":"%s"}
						""".formatted(inicio, fin)))
				.andExpect(status().isConflict());

		mvc.perform(get(ruta + "/ventanas").param("desde", desde.toString()).param("hasta", hasta.toString())
				.with(produccion))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));
		mvc.perform(get(ruta).param("estado", "COMPLETADA").with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].resultado").value("Revisión semanal completada"));
		mvc.perform(get("/api/v1/maquinas/{id}/antecedentes/revisiones-preventivas", maquina).with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(revisionId))
				.andExpect(jsonPath("$.content[0].estado").value("COMPLETADA"))
				.andExpect(jsonPath("$.content[0].resultado").value("Revisión semanal completada"));

		mvc.perform(put("/api/v1/planes-preventivos/{id}", planId).with(responsable).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"maquinaId":"%s","tipoVencimiento":"FECHA","frecuenciaTiempo":"7 days",
						 "fechaBase":"%s","actividades":"Revisión semanal","activo":true}
						""".formatted(otraMaquina, Instant.now().minus(8, ChronoUnit.DAYS))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.maquinaId").value(otraMaquina));
		mvc.perform(get("/api/v1/maquinas/{id}/antecedentes/revisiones-preventivas", maquina).with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(revisionId));
		mvc.perform(get("/api/v1/maquinas/{id}/antecedentes/revisiones-preventivas", otraMaquina).with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(0));
		mvc.perform(get(ruta).param("maquinaId", maquina).with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1));
		mvc.perform(get(ruta).param("maquinaId", otraMaquina).with(tecnico))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(0));
	}

	private String guardarOrdenProgramada(String linea) {
		return guardarOrdenConLinea(linea, "PROGRAMADA");
	}

	private String guardarOrdenConLinea(String linea, String estado) {
		UUID id = UUID.randomUUID();
		int filas = jdbc.update("""
				INSERT INTO ordenes_produccion (id, codigo, area_id, linea_id, estado)
				SELECT ?, ?, area_id, id, ? FROM lineas WHERE id = ?
				""", id, "PRUEBA-" + id, estado, UUID.fromString(linea));
		assertThat(filas).isEqualTo(1);
		return id.toString();
	}

	private String altaVersionParaOrden(boolean productoActivo) throws Exception {
		String producto = alta("productos", """
				{"codigo":"%s","nombre":"Producto de orden de prueba","unidad":"ud","activo":%b}
				""".formatted("PROD-ORDEN-" + UUID.randomUUID(), productoActivo)).path("id").asText();
		return alta("versiones-producto", """
				{"productoId":"%s","version":1}
				""".formatted(producto)).path("id").asText();
	}

	private static String datosAltaOrden(String area, String version) {
		return """
				{"areaId":"%s","versionId":"%s","cantidadObjetivo":12.5,"fechaObjetivo":"2026-12-15"}
				""".formatted(area, version);
	}

	private static String datosTrasladoOrden(String linea) {
		return """
				{"lineaId":"%s"}
				""".formatted(linea);
	}

	private String altaArea(String nombre) throws Exception {
		return deserializar(enviarAlta("areas", """
				{"nombre":"%s","activo":true}
				""".formatted(nombre), user("administrador")).andExpect(status().isCreated())).path("id").asText();
	}

	private String altaUsuario(String identidad, String area, boolean activo) throws Exception {
		return deserializar(enviarAlta("usuarios", """
				{"nombre":"%s","referenciaAutenticacion":"%s","areasIds":["%s"],"activo":%b}
				""".formatted(identidad, identidad, area, activo), user("administrador"))
				.andExpect(status().isCreated())).path("id").asText();
	}

	private String altaPersona(String identificacion, String nombre, boolean activo) throws Exception {
		String usuario = altaUsuario("cuenta-" + identificacion, areaPruebas, true);
		return alta("personas", """
				{"identificacion":"%s","nombre":"%s","activo":%b,"usuarioId":"%s"}
				""".formatted(identificacion, nombre, activo, usuario)).path("id").asText();
	}

	private JsonNode asignarRol(String usuarioId, String codigo) throws Exception {
		return deserializar(enviarAlta("usuario-roles", comandoRol(usuarioId, codigo), user("administrador"))
				.andExpect(status().isCreated()));
	}

	private String comandoRol(String usuarioId, String codigo) {
		String id = roles.findAll().stream().filter(rol -> codigo.equals(rol.getCodigo()))
				.findFirst().orElseThrow().getId().toString();
		return """
				{"usuarioId":"%s","rolId":"%s"}
				""".formatted(usuarioId, id);
	}

	private static String reporteEn(String area) {
		return """
				{"areaId":"%s","ubicacion":"Pasillo","descripcion":"Hay un obstáculo"}
				""".formatted(area);
	}

	private static MockMultipartFile parteReporte(String area) {
		return new MockMultipartFile("reporte", "reporte.json", MediaType.APPLICATION_JSON_VALUE,
				reporteEn(area).getBytes(StandardCharsets.UTF_8));
	}

	private static byte[] datosImagen(String formato) throws Exception {
		BufferedImage imagen = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		assertThat(ImageIO.write(imagen, formato, bytes)).isTrue();
		return bytes.toByteArray();
	}

	private String altaOperacionProducto(String version, String nombre, int secuencia) throws Exception {
		return alta("operaciones-producto", """
				{"versionId":"%s","nombre":"%s","secuencia":%d}
				""".formatted(version, nombre, secuencia)).path("id").asText();
	}

	private JsonNode alta(String recurso, String datos) throws Exception {
		return altaComo(recurso, datos, user("operador"));
	}

	private JsonNode altaComo(String recurso, String datos, RequestPostProcessor usuario) throws Exception {
		return deserializar(enviarAlta(recurso, datos, usuario).andExpect(status().isCreated()));
	}

	private RequestPostProcessor usuarioDeArea(String identidad, String area, String rol) throws Exception {
		String usuario = altaUsuario(identidad, area, true);
		asignarRol(usuario, rol);
		return user(identidad);
	}

	private ResultActions enviarAlta(String recurso, String datos, RequestPostProcessor usuario) throws Exception {
		return mvc.perform(post("/api/v1/" + recurso).with(usuario).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(datos));
	}

	private JsonNode deserializar(ResultActions resultado) throws Exception {
		return jsonMapper.readTree(resultado.andReturn().getResponse().getContentAsString());
	}


	@Test
	void recepcionControlaParcialesLotesYContabilizacionUnica() throws Exception {
		String area = altaArea("Área de recepción HU15");
		var inventario = usuarioDeArea("inventario-hu15", area, "INVENTARIO");
		var ajeno = usuarioDeArea("ajeno-hu15", areaPruebas, "INVENTARIO");
		UUID proveedor = UUID.randomUUID(), articulo = UUID.randomUUID(), lote = UUID.randomUUID();
		UUID almacen = UUID.randomUUID(), otroAlmacen = UUID.randomUUID();
		jdbc.update("INSERT INTO proveedores (id, activo) VALUES (?, true)", proveedor);
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote, unidad) VALUES (?, true, true, 'kg')", articulo);
		jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) VALUES (?, ?, ?)", lote, articulo, UUID.fromString(area));
		UUID loteAjeno = UUID.randomUUID();
		jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) VALUES (?, ?, ?)", loteAjeno, articulo,
				UUID.fromString(areaPruebas));
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true), (?, true)", almacen, otroAlmacen);
		String cabecera = """
				{"proveedorId":"%s","areaId":"%s","referenciaCompra":"OC-15"}
				""".formatted(proveedor, area);
		String primera = altaComo("recepciones", cabecera, inventario).path("id").asText();
		String segunda = altaComo("recepciones", cabecera, inventario).path("id").asText();
		mvc.perform(get("/api/v1/recepciones/{id}", primera).with(ajeno)).andExpect(status().isNotFound());

		String detalle = """
				{"recepcionId":"%s","articuloId":"%s","loteId":"%s","cantidad":%d,
				 "cantidadEsperada":10,"referenciaLineaCompra":"1","condicion":"%s","observaciones":"%s","claveOperacion":"%s"}
				""";
		enviarAlta("detalles-recepcion", detalle.formatted(primera, articulo, UUID.randomUUID(), 4, "CONFORME", "", UUID.randomUUID()),
				inventario).andExpect(status().isNotFound());
		enviarAlta("detalles-recepcion", detalle.formatted(primera, articulo, loteAjeno, 4, "CONFORME", "", UUID.randomUUID()),
				inventario).andExpect(status().isNotFound());
		for (String observacion : List.of("123", "true", "{}", "[]", "null")) {
			String datosDanado = detalle.formatted(primera, articulo, lote, 1, "DANADO", "REEMPLAZAR", UUID.randomUUID())
					.replace("\"REEMPLAZAR\"", observacion);
			enviarAlta("detalles-recepcion", datosDanado, inventario).andExpect(status().isBadRequest());
		}
		UUID clave = UUID.randomUUID();
		String datosParcial = detalle.formatted(primera, articulo, lote, 4, "CONFORME", "", clave);
		var parcial = altaComo("detalles-recepcion", datosParcial, inventario);
		assertThat(altaComo("detalles-recepcion", datosParcial, inventario)).isEqualTo(parcial);
		enviarAlta("detalles-recepcion", detalle.formatted(primera, articulo, lote, 5, "CONFORME", "", clave),
				inventario).andExpect(status().isConflict());
		mvc.perform(put("/api/v1/articulos/{id}", articulo).with(inventario).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"HU15-KG\",\"nombre\":\"Material recibido\",\"categoria\":\"Material\",\"unidad\":\"g\",\"requiereLote\":true,\"activo\":true}"))
				.andExpect(status().isConflict());
		UUID otroArticulo = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, true)", otroArticulo);
		mvc.perform(put("/api/v1/lotes/{id}", lote).with(inventario).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"articuloId\":\"%s\",\"areaId\":\"%s\"}".formatted(otroArticulo, area)))
				.andExpect(status().isConflict());
		mvc.perform(put("/api/v1/lotes/{id}", lote).with(inventario).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"articuloId\":\"%s\",\"areaId\":\"%s\",\"codigo\":\"LOTE-HU15\"}".formatted(articulo, area)))
				.andExpect(status().isOk());
		for (String invisible : List.of("\u200B", "\u00A0", "\u2800\u034F")) {
			enviarAlta("detalles-recepcion",
					detalle.formatted(segunda, articulo, lote, 11, "CONFORME", invisible, UUID.randomUUID()),
					inventario).andExpect(status().isBadRequest());
			enviarAlta("detalles-recepcion",
					detalle.formatted(segunda, articulo, lote, 1, "DANADO", invisible, UUID.randomUUID()),
					inventario).andExpect(status().isBadRequest());
		}
		assertThat(parcial.path("cantidadPendiente").asInt()).isEqualTo(6);
		var pendiente = altaComo("detalles-recepcion",
				detalle.formatted(segunda, articulo, lote, 6, "PENDIENTE_INSPECCION", "Embalaje húmedo", UUID.randomUUID()), inventario);
		assertThat(pendiente.path("cantidadRecibidaAcumulada").asInt()).isEqualTo(10);
		assertThat(pendiente.path("cantidadPendiente").asInt()).isZero();
		enviarAlta("detalles-recepcion", detalle.formatted(segunda, articulo, lote, 1, "CONFORME", "", UUID.randomUUID()),
				inventario).andExpect(status().isBadRequest());

		String destino = "{\"almacenId\":\"%s\"}".formatted(almacen);
		String entrada = "detalles-recepcion/" + parcial.path("id").asText() + "/contabilizacion";
		enviarAlta(entrada, destino, ajeno).andExpect(status().isNotFound());
		enviarAlta("detalles-recepcion/" + pendiente.path("id").asText() + "/contabilizacion", destino, inventario)
				.andExpect(status().isConflict());
		jdbc.update("UPDATE lotes SET area_id=? WHERE id=?", UUID.fromString(areaPruebas), lote);
		enviarAlta(entrada, destino, inventario).andExpect(status().isNotFound());
		jdbc.update("UPDATE lotes SET area_id=? WHERE id=?", UUID.fromString(area), lote);
		var movimiento = deserializar(enviarAlta(entrada, destino, inventario).andExpect(status().isOk()));
		var reintento = deserializar(enviarAlta(entrada, destino, inventario).andExpect(status().isOk()));
		assertThat(reintento).isEqualTo(movimiento);
		enviarAlta(entrada, "{\"almacenId\":\"%s\"}".formatted(otroAlmacen), inventario)
				.andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT sum(cantidad) FROM movimientos_inventario WHERE articulo_id = ?",
				java.math.BigDecimal.class, articulo)).isEqualByComparingTo("4");
	}

	@Test
	void movimientoDeRecepcionSinLoteHeredaElArea() throws Exception {
		String area = altaArea("Área exclusiva de recepción");
		var inventario = usuarioDeArea("inventario-recepcion-ambito", area, "INVENTARIO");
		var ajeno = usuarioDeArea("ajeno-recepcion-ambito", areaPruebas, "INVENTARIO");
		UUID proveedor = UUID.randomUUID(), articulo = UUID.randomUUID(), almacen = UUID.randomUUID();
		jdbc.update("INSERT INTO proveedores (id, activo) VALUES (?, true)", proveedor);
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, false)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		String recepcion = altaComo("recepciones", """
				{"proveedorId":"%s","areaId":"%s"}
				""".formatted(proveedor, area), inventario).path("id").asText();
		String detalle = altaComo("detalles-recepcion", """
				{"recepcionId":"%s","articuloId":"%s","cantidad":5,"condicion":"CONFORME","claveOperacion":"%s"}
				""".formatted(recepcion, articulo, UUID.randomUUID()), inventario).path("id").asText();
		String movimiento = deserializar(enviarAlta("detalles-recepcion/" + detalle + "/contabilizacion",
				"{\"almacenId\":\"%s\"}".formatted(almacen), inventario).andExpect(status().isOk())).path("movimientoId").asText();
		mvc.perform(get("/api/v1/movimientos-inventario/{id}", movimiento).with(inventario)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/movimientos-inventario/{id}", movimiento).with(ajeno)).andExpect(status().isNotFound());
		assertThat(deserializar(mvc.perform(get("/api/v1/movimientos-inventario").with(ajeno)).andExpect(status().isOk()))
				.toString()).doesNotContain(movimiento);
	}

	@Test
	void regularizaRecepcionSinLoteNiAreaConAuditoriaYAlcance() throws Exception {
		String area = altaArea("Área acreditada de recepción histórica");
		var inventario = usuarioDeArea("inventario-recepcion-historica", area, "INVENTARIO");
		var ajeno = usuarioDeArea("ajeno-recepcion-historica", areaPruebas, "INVENTARIO");
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID();
		UUID recepcion = UUID.randomUUID(), detalle = UUID.randomUUID(), movimiento = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote, unidad) VALUES (?, true, false, 'kg')", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO recepciones (id, recibida_en) VALUES (?, now())", recepcion);
		jdbc.update("INSERT INTO detalles_recepcion (id, recepcion_id, articulo_id, cantidad, condicion) VALUES (?, ?, ?, 4, 'PENDIENTE_INSPECCION')",
				detalle, recepcion, articulo);
		jdbc.update("""
				INSERT INTO movimientos_inventario (id, tipo, almacen_id, articulo_id, detalle_recepcion_id, cantidad)
				VALUES (?, 'ENTRADA', ?, ?, ?, 4)
				""", movimiento, almacen, articulo, detalle);

		var saldoAntes = saldoDe(consultarExistencias("/api/v1/existencias-inventario?articuloId=" + articulo, inventario),
				articulo, "SIN_LOTE");
		assertThat(saldoAntes.path("existentes").asInt()).isEqualTo(4);
		assertThat(saldoAntes.path("disponibles").asInt()).isZero();
		mvc.perform(get("/api/v1/movimientos-inventario/{id}", movimiento).with(inventario)).andExpect(status().isNotFound());
		String pendientes = "/api/v1/recepciones/historicas-sin-area";
		mvc.perform(get(pendientes).with(inventario)).andExpect(status().isForbidden());
		assertThat(deserializar(mvc.perform(get(pendientes).with(user("administrador"))).andExpect(status().isOk()))
				.toString()).contains(recepcion.toString());

		String ruta = "/api/v1/recepciones/{id}/area-historica";
		String datos = "{\"areaId\":\"%s\",\"justificacion\":\"Registro físico de almacén verificado\"}".formatted(area);
		mvc.perform(put(ruta, recepcion).with(inventario).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isForbidden());
		var admin = user("administrador");
		mvc.perform(put(ruta, recepcion).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.replace("Registro físico de almacén verificado", "\\u200b"))).andExpect(status().isBadRequest());
		mvc.perform(put(ruta, recepcion).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isOk()).andExpect(jsonPath("$.areaId").value(area));
		mvc.perform(put(ruta, recepcion).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isOk());
		mvc.perform(put(ruta, recepcion).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.replace(area, areaPruebas))).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/movimientos-inventario/{id}", movimiento).with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.detalleRecepcionId").value(detalle.toString()));
		mvc.perform(get("/api/v1/movimientos-inventario/{id}", movimiento).with(ajeno)).andExpect(status().isNotFound());
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM auditoria_cambios WHERE entidad = 'recepciones' AND registro_id = ?
				  AND accion = 'ASIGNAR_AREA_HISTORICA' AND usuario_id IS NOT NULL
				  AND motivo = 'Registro físico de almacén verificado'
				""", Integer.class, recepcion)).isEqualTo(1);
		var saldoDespues = saldoDe(consultarExistencias("/api/v1/existencias-inventario?articuloId=" + articulo, inventario),
				articulo, "SIN_LOTE");
		assertThat(saldoDespues.path("existentes").asInt()).isEqualTo(4);
		assertThat(saldoDespues.path("bloqueadas").asInt()).isEqualTo(4);
		assertThat(saldoDespues.path("disponibles").asInt()).isZero();
		enviarAlta("detalles-recepcion/" + detalle + "/contabilizacion",
				"{\"almacenId\":\"%s\"}".formatted(almacen), inventario).andExpect(status().isConflict());
		enviarAlta("movimientos-inventario", """
				{"tipo":"SALIDA","articuloId":"%s","almacenId":"%s","cantidad":1,"claveOperacion":"%s"}
				""".formatted(articulo, almacen, UUID.randomUUID()), inventario).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE detalle_recepcion_id = ?",
				Integer.class, detalle)).isEqualTo(1);
	}

	@Test
	void actualizaRecepcionesDespuesDeCalidadV38() {
		String esquema = "calidad_antes_de_recepciones";
		var configuracion = Flyway.configure().dataSource(dataSource).schemas(esquema).defaultSchema(esquema)
				.locations("classpath:db/migration");
		var calidad = configuracion.target(MigrationVersion.fromVersion("38")).load();
		calidad.migrate();
		assertThat(calidad.info().current().getVersion()).isEqualTo(MigrationVersion.fromVersion("38"));
		UUID area = UUID.randomUUID(), areaAjena = UUID.randomUUID(), articulo = UUID.randomUUID();
		UUID lote = UUID.randomUUID(), loteAjeno = UUID.randomUUID(), almacen = UUID.randomUUID();
		UUID recepcion = UUID.randomUUID(), detalle = UUID.randomUUID(), sinEvidencia = UUID.randomUUID();
		UUID ambigua = UUID.randomUUID(), movimiento = UUID.randomUUID();
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.areas (id, nombre) VALUES (?, 'A'), (?, 'B')", area, areaAjena);
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.articulos (id) VALUES (?)", articulo);
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.almacenes (id) VALUES (?)", almacen);
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.lotes (id, articulo_id, area_id) VALUES (?, ?, ?), (?, ?, ?)",
				lote, articulo, area, loteAjeno, articulo, areaAjena);
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.recepciones (id) VALUES (?), (?), (?)",
				recepcion, sinEvidencia, ambigua);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.detalles_recepcion (id, recepcion_id, articulo_id, lote_id, cantidad)
				VALUES (?, ?, ?, ?, 4), (?, ?, ?, NULL, 4), (?, ?, ?, ?, 2), (?, ?, ?, ?, 2)
				""", detalle, recepcion, articulo, lote, UUID.randomUUID(), sinEvidencia, articulo,
				UUID.randomUUID(), ambigua, articulo, lote, UUID.randomUUID(), ambigua, articulo, loteAjeno);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.movimientos_inventario
				(id, tipo, almacen_id, articulo_id, lote_id, detalle_recepcion_id, cantidad)
				VALUES (?, 'ENTRADA', ?, ?, ?, ?, 2), (?, 'ENTRADA', ?, ?, ?, ?, 2)
				""", movimiento, almacen, articulo, lote, detalle, UUID.randomUUID(), almacen, articulo, lote, detalle);

		UUID proveedor = UUID.randomUUID(), articuloDistinto = UUID.randomUUID(), loteDistinto = UUID.randomUUID();
		UUID compraPrimera = UUID.randomUUID(), compraIncoherente = UUID.randomUUID();
		String referenciaLarga = java.util.stream.IntStream.range(0, 240)
				.mapToObj(i -> UUID.randomUUID().toString()).collect(java.util.stream.Collectors.joining());
		assertThat(referenciaLarga).hasSize(8640);
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.proveedores (id) VALUES (?)", proveedor);
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.articulos (id) VALUES (?)", articuloDistinto);
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.lotes (id, articulo_id, area_id) VALUES (?, ?, ?)",
				loteDistinto, articuloDistinto, area);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.recepciones (id, proveedor_id, referencia_compra, recibida_en)
				VALUES (?, ?, ?, '2026-01-01T00:00:00Z'), (?, ?, ?, '2026-01-02T00:00:00Z')
				""", compraPrimera, proveedor, referenciaLarga, compraIncoherente, proveedor, referenciaLarga + "\u200B");
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.detalles_recepcion
				(id, recepcion_id, articulo_id, lote_id, cantidad, cantidad_esperada, referencia_linea_compra)
				VALUES (?, ?, ?, ?, 4, 10, ?), (?, ?, ?, ?, 6, 10, ?)
				""", UUID.randomUUID(), compraPrimera, articulo, lote, referenciaLarga,
				UUID.randomUUID(), compraIncoherente, articuloDistinto, loteDistinto, referenciaLarga);
		UUID recepcionOrigenAjeno = UUID.randomUUID(), detalleConOrigen = UUID.randomUUID(), loteConOrigen = UUID.randomUUID();
		UUID ordenAjena = UUID.randomUUID(), operacionAjena = UUID.randomUUID(), movimientoOrigen = UUID.randomUUID();
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.ordenes_produccion (id, area_id) VALUES (?, ?)",
				ordenAjena, areaAjena);
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.operaciones_orden (id, orden_id) VALUES (?, ?)",
				operacionAjena, ordenAjena);
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.lotes (id, articulo_id, area_id) VALUES (?, ?, ?)",
				loteConOrigen, articulo, area);
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.recepciones (id) VALUES (?)", recepcionOrigenAjeno);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.detalles_recepcion (id, recepcion_id, articulo_id, lote_id, cantidad)
				VALUES (?, ?, ?, ?, 1)
				""", detalleConOrigen, recepcionOrigenAjeno, articulo, loteConOrigen);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.movimientos_inventario
				(id, tipo, almacen_id, articulo_id, lote_id, operacion_orden_id, cantidad)
				VALUES (?, 'SALIDA', ?, ?, ?, ?, 1)
				""", movimientoOrigen, almacen, articulo, loteConOrigen, operacionAjena);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.movimientos_inventario
				(id, tipo, almacen_id, articulo_id, lote_id, movimiento_origen_id, detalle_recepcion_id, cantidad)
				VALUES (?, 'DEVOLUCION', ?, ?, ?, ?, ?, 1)
				""", UUID.randomUUID(), almacen, articulo, loteConOrigen, movimientoOrigen, detalleConOrigen);
		jdbc.update("UPDATE calidad_antes_de_recepciones.detalles_recepcion SET condicion = 'PENDIENTE_INSPECCION' WHERE id = ?", detalle);
		var recepciones = configuracion.target(MigrationVersion.fromVersion("44")).load();
		assertThat(recepciones.info().pending()).extracting(m -> m.getVersion().getVersion())
				.containsExactly("39", "40", "41", "42", "43", "44");
		assertThat(recepciones.migrate().migrationsExecuted).isEqualTo(6);
		recepciones.validate();
		UUID bloqueoPrevio = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.bloqueos_lote (id, lote_id, almacen_id, cantidad)
				VALUES (?, ?, ?, 4)
				""", bloqueoPrevio, lote, almacen);
		// Mismo lote en otro almacén. Solo la suma de ambos bloqueos alcanza la recepción.
		UUID otroAlmacen = UUID.randomUUID(), otroDetalle = UUID.randomUUID();
		UUID primero = UUID.randomUUID(), segundo = UUID.randomUUID();
		jdbc.update("INSERT INTO calidad_antes_de_recepciones.almacenes (id) VALUES (?)", otroAlmacen);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.detalles_recepcion
				(id, recepcion_id, articulo_id, lote_id, cantidad, condicion)
				VALUES (?, ?, ?, ?, 4, 'DANADO')
				""", otroDetalle, recepcion, articulo, lote);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.movimientos_inventario
				(id, tipo, almacen_id, articulo_id, lote_id, detalle_recepcion_id, cantidad)
				VALUES (?, 'ENTRADA', ?, ?, ?, ?, 4), (?, 'ENTRADA', ?, ?, ?, NULL, 6)
				""", UUID.randomUUID(), otroAlmacen, articulo, lote, otroDetalle, UUID.randomUUID(), otroAlmacen, articulo, lote);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.bloqueos_lote (id, lote_id, almacen_id, cantidad, bloqueado_en)
				VALUES (?, ?, ?, 5, '2026-01-02'), (?, ?, ?, 5, '2026-01-01')
				""", segundo, lote, otroAlmacen, primero, lote, otroAlmacen);
		UUID loteUnico = UUID.randomUUID(), detalleUnico = UUID.randomUUID();
		UUID loteMixto = UUID.randomUUID(), detalleMixto = UUID.randomUUID();
		UUID sinAlmacenUnico = UUID.randomUUID(), sinAlmacenAmbiguo = UUID.randomUUID();
		UUID mixtoLocal = UUID.randomUUID(), mixtoGlobal = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.lotes (id, articulo_id, area_id) VALUES (?, ?, ?), (?, ?, ?)
				""", loteUnico, articulo, area, loteMixto, articulo, area);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.detalles_recepcion
				(id, recepcion_id, articulo_id, lote_id, cantidad, condicion)
				VALUES (?, ?, ?, ?, 4, 'DANADO'), (?, ?, ?, ?, 4, 'DANADO')
				""", detalleUnico, recepcion, articulo, loteUnico, detalleMixto, recepcion, articulo, loteMixto);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.movimientos_inventario
				(id, tipo, almacen_id, articulo_id, lote_id, detalle_recepcion_id, cantidad)
				VALUES (?, 'ENTRADA', ?, ?, ?, ?, 4), (?, 'ENTRADA', ?, ?, ?, ?, 4),
				       (?, 'ENTRADA', ?, ?, ?, NULL, 6)
				""", UUID.randomUUID(), almacen, articulo, loteUnico, detalleUnico,
				UUID.randomUUID(), almacen, articulo, loteMixto, detalleMixto,
				UUID.randomUUID(), almacen, articulo, loteMixto);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.bloqueos_lote (id, lote_id, cantidad)
				VALUES (?, ?, 4), (?, ?, 4)
				""", sinAlmacenUnico, loteUnico, sinAlmacenAmbiguo, lote);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.bloqueos_lote (id, lote_id, almacen_id, cantidad, bloqueado_en)
				VALUES (?, ?, ?, 8, '2026-01-02'), (?, ?, NULL, 2, '2026-01-01')
				""", mixtoLocal, loteMixto, almacen, mixtoGlobal, loteMixto);
		var neto = configuracion.target(MigrationVersion.fromVersion("45")).load();
		assertThat(neto.migrate().migrationsExecuted).isEqualTo(1);
		neto.validate();
		assertThat(jdbc.queryForObject("""
				SELECT cantidad_recepcion FROM calidad_antes_de_recepciones.bloqueos_lote WHERE id = ?
				""", java.math.BigDecimal.class, bloqueoPrevio)).isEqualByComparingTo("4");
		assertThat(jdbc.queryForList("""
				SELECT cantidad_recepcion FROM calidad_antes_de_recepciones.bloqueos_lote
				WHERE lote_id = ? AND almacen_id = ? ORDER BY bloqueado_en
				""", java.math.BigDecimal.class, lote, otroAlmacen))
				.containsExactly(java.math.BigDecimal.ZERO, java.math.BigDecimal.valueOf(4));
		assertThat(jdbc.queryForObject("""
				SELECT cantidad_recepcion FROM calidad_antes_de_recepciones.bloqueos_lote WHERE id = ?
				""", java.math.BigDecimal.class, sinAlmacenUnico)).isEqualByComparingTo("4");
		assertThat(jdbc.queryForObject("""
				SELECT almacen_id FROM calidad_antes_de_recepciones.cruces_recepcion_calidad
				WHERE id = ? AND cantidad = 4
				""", UUID.class, sinAlmacenUnico)).isEqualTo(almacen);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM calidad_antes_de_recepciones.cruces_recepcion_calidad WHERE id = ?
				""", Integer.class, sinAlmacenAmbiguo)).isZero();
		assertThat(jdbc.queryForList("""
				SELECT cantidad_recepcion FROM calidad_antes_de_recepciones.bloqueos_lote
				WHERE id IN (?, ?) ORDER BY bloqueado_en
				""", java.math.BigDecimal.class, mixtoLocal, mixtoGlobal))
				.allSatisfy(valor -> assertThat(valor).isEqualByComparingTo("2")).hasSize(2);
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.movimientos_inventario
				(id, tipo, almacen_id, articulo_id, lote_id, cantidad)
				VALUES (?, 'ENTRADA', ?, ?, ?, 6)
				""", UUID.randomUUID(), otroAlmacen, articulo, loteUnico);
		assertThat(jdbc.queryForList("""
				SELECT almacen_id FROM calidad_antes_de_recepciones.cruces_recepcion_calidad
				WHERE id = ? AND cantidad = 4
				""", UUID.class, sinAlmacenUnico)).containsExactly(almacen);
		assertThat(jdbc.queryForObject("""
				SELECT cantidad FROM calidad_antes_de_recepciones.entradas_recepcion_restringidas
				WHERE articulo_id = ? AND almacen_id = ? AND lote_id = ?
				""", java.math.BigDecimal.class, articulo, almacen, lote)).isEqualByComparingTo("4");
		assertThat(jdbc.queryForObject("""
				SELECT area_id FROM calidad_antes_de_recepciones.recepciones WHERE id = ?
				""", UUID.class, compraPrimera)).isEqualTo(area);
		assertThat(jdbc.queryForObject("""
				SELECT area_id FROM calidad_antes_de_recepciones.recepciones WHERE id = ?
				""", UUID.class, compraIncoherente)).isNull();
		assertThat(jdbc.queryForObject("""
				SELECT referencia_compra FROM calidad_antes_de_recepciones.recepciones WHERE id = ?
				""", String.class, compraIncoherente)).isEqualTo(referenciaLarga + "\u200B");
		assertThat(jdbc.queryForObject("SELECT area_id FROM calidad_antes_de_recepciones.recepciones WHERE id = ?",
				UUID.class, recepcion)).isEqualTo(area);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM calidad_antes_de_recepciones.recepciones
				WHERE id IN (?, ?, ?) AND area_id IS NULL
				""", Integer.class, sinEvidencia, ambigua, recepcionOrigenAjeno)).isEqualTo(3);
		assertThat(jdbc.queryForObject("""
				SELECT sum(CASE WHEN tipo = 'SALIDA' THEN -cantidad ELSE cantidad END)
				FROM calidad_antes_de_recepciones.movimientos_inventario
				WHERE articulo_id = ? AND almacen_id = ? AND lote_id = ?
				""", java.math.BigDecimal.class, articulo, almacen, lote)).isEqualByComparingTo("4");
		assertThat(jdbc.queryForObject("""
				SELECT detalle_recepcion_id FROM calidad_antes_de_recepciones.movimientos_inventario WHERE id = ?
				""", UUID.class, movimiento)).isEqualTo(detalle);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM calidad_antes_de_recepciones.movimientos_inventario
				WHERE detalle_recepcion_id = ? AND NOT contabilizacion_recepcion
				""", Integer.class, detalle)).isEqualTo(2);
		UUID detalleNuevo = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO calidad_antes_de_recepciones.detalles_recepcion (id, recepcion_id, articulo_id, lote_id)
				VALUES (?, ?, ?, ?)
				""", detalleNuevo, recepcion, articulo, lote);
		String entradaNueva = """
				INSERT INTO calidad_antes_de_recepciones.movimientos_inventario
				(id, tipo, almacen_id, articulo_id, lote_id, detalle_recepcion_id, cantidad, contabilizacion_recepcion)
				VALUES (?, 'ENTRADA', ?, ?, ?, ?, 1, true)
				""";
		jdbc.update(entradaNueva, UUID.randomUUID(), almacen, articulo, lote, detalleNuevo);
		assertThatThrownBy(() -> jdbc.update(entradaNueva, UUID.randomUUID(), almacen, articulo, lote, detalleNuevo))
				.isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
	}
	@Test
	void recepcionHistoricaUsaElLoteDelMovimientoYRectificaSoloConEvidencia() throws Exception {
		String area = altaArea("Área comprobada por movimiento histórico");
		var inventario = usuarioDeArea("inventario-legado-evidencia", area, "INVENTARIO");
		var ajeno = usuarioDeArea("inventario-legado-ajeno", areaPruebas, "INVENTARIO");
		var admin = user("administrador");
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID(), lote = UUID.randomUUID();
		UUID recepcion = UUID.randomUUID(), detalle = UUID.randomUUID(), movimiento = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, true)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) VALUES (?, ?, ?)", lote, articulo, UUID.fromString(area));
		jdbc.update("INSERT INTO recepciones (id) VALUES (?)", recepcion);
		jdbc.update("INSERT INTO detalles_recepcion (id, recepcion_id, articulo_id, cantidad, condicion) VALUES (?, ?, ?, 4, 'PENDIENTE_INSPECCION')",
				detalle, recepcion, articulo);
		jdbc.update("""
				INSERT INTO movimientos_inventario (id,tipo,articulo_id,almacen_id,lote_id,detalle_recepcion_id,cantidad)
				VALUES (?, 'ENTRADA', ?, ?, ?, ?, 4)
				""", movimiento, articulo, almacen, lote, detalle);

		String ruta = "/api/v1/recepciones/{id}/area-historica";
		String datos = """
				{"areaId":"%s","justificacion":"Remisión y lote contrastados"}
				""".formatted(area);
		for (String motivo : List.of("123", "true", "null", "[]", "{}", "\"\\u200B\"")) {
			mvc.perform(put(ruta, recepcion).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
					.content("{\"areaId\":\"%s\",\"justificacion\":%s}".formatted(area, motivo)))
					.andExpect(status().isBadRequest());
		}
		mvc.perform(put(ruta, recepcion).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(datos.replace(area, areaPruebas))).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT area_id FROM recepciones WHERE id=?", UUID.class, recepcion)).isNull();

		// Simula una recepción que había sido asignada por la versión anterior.
		jdbc.update("UPDATE recepciones SET area_id=? WHERE id=?", UUID.fromString(areaPruebas), recepcion);
		mvc.perform(put(ruta, recepcion).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isOk()).andExpect(jsonPath("$.areaId").value(area));
		mvc.perform(get("/api/v1/movimientos-inventario/{id}", movimiento).with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.cantidad").value(4));
		mvc.perform(get("/api/v1/movimientos-inventario/{id}", movimiento).with(ajeno)).andExpect(status().isNotFound());
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM auditoria_cambios WHERE registro_id=? AND accion='RECTIFICAR_AREA_HISTORICA'
				  AND valores_anteriores ->> 'areaId'=? AND valores_nuevos ->> 'areaId'=?
				""", Integer.class, recepcion, areaPruebas, area)).isEqualTo(1);

		UUID loteAjeno = UUID.randomUUID();
		jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) VALUES (?, ?, ?)", loteAjeno, articulo,
				UUID.fromString(areaPruebas));
		jdbc.update("UPDATE detalles_recepcion SET lote_id=? WHERE id=?", loteAjeno, detalle);
		mvc.perform(put(ruta, recepcion).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(datos))
				.andExpect(status().isConflict());
	}

	@Test
	void recepcionesAgrupaLasReferenciasEquivalentesAunqueCompitanEntregas() throws Exception {
		String area = altaArea("Área de compras normalizadas");
		var inventario = usuarioDeArea("inventario-referencias-equivalentes", area, "INVENTARIO");
		UUID proveedor = UUID.randomUUID(), articulo = UUID.randomUUID(), almacen = UUID.randomUUID();
		jdbc.update("INSERT INTO proveedores (id, activo) VALUES (?, true)", proveedor);
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote, unidad) VALUES (?, true, false, 'kg')", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);

		String compra = """
				{"proveedorId":"%s","areaId":"%s","referenciaCompra":"%s"}
				""";
		String primera = altaComo("recepciones", compra.formatted(proveedor, area, "OC-15"), inventario).path("id").asText();
		String segunda = altaComo("recepciones", compra.formatted(proveedor, area, "ＯＣ-15\u200B"), inventario).path("id").asText();
		assertThat(segunda).isNotEqualTo(primera);
		String entrega = """
				{"recepcionId":"%s","articuloId":"%s","cantidad":6,"cantidadEsperada":10,
				 "referenciaLineaCompra":"%s","condicion":"CONFORME","claveOperacion":"%s","observaciones":"%s"}
				""";
		UUID clavePrimera = UUID.randomUUID();
		String datosPrimera = entrega.formatted(primera, articulo, "1", clavePrimera, "");
		var parcial = altaComo("detalles-recepcion", datosPrimera, inventario);
		assertThat(altaComo("detalles-recepcion", entrega.formatted(primera, articulo, "１\u200B", clavePrimera, ""),
				inventario)).isEqualTo(parcial);
		// También deben sumar las referencias ya registradas con caracteres invisibles.
		jdbc.update("UPDATE recepciones SET referencia_compra=? WHERE id=?", "OC-15\u200B", UUID.fromString(primera));
		jdbc.update("UPDATE detalles_recepcion SET referencia_linea_compra=? WHERE id=?", "1\u200B",
				UUID.fromString(parcial.path("id").asText()));
		for (String linea : List.of("1\u200B", "１", "1\u00AD", "1\u2060", "1\\u0001")) {
			enviarAlta("detalles-recepcion", entrega.formatted(segunda, articulo, linea, UUID.randomUUID(), ""),
					inventario).andExpect(status().isBadRequest());
		}
		enviarAlta("recepciones", compra.formatted(proveedor, area, "\u200B"), inventario).andExpect(status().isBadRequest());

		// Dos altas independientes de 3 kg disputan los 4 pendientes de la misma línea.
		CyclicBarrier barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			List<Callable<Integer>> solicitudes = List.of(primera, segunda).stream().<Callable<Integer>>map(id -> () -> {
				barrera.await(10, TimeUnit.SECONDS);
				String datos = entrega.formatted(id, articulo, "１\u200B", UUID.randomUUID(), "")
						.replace("\"cantidad\":6", "\"cantidad\":3");
				return enviarAlta("detalles-recepcion", datos, inventario).andReturn().getResponse().getStatus();
			}).toList();
			var resultados = ejecutor.invokeAll(solicitudes, 15, TimeUnit.SECONDS);
			assertThat(List.of(resultados.get(0).get(), resultados.get(1).get())).containsExactlyInAnyOrder(201, 400);
		}
		var exceso = altaComo("detalles-recepcion", entrega.formatted(segunda, articulo, "1", UUID.randomUUID(),
				"El proveedor entregó unidades adicionales"), inventario);
		assertThat(exceso.path("cantidadRecibidaAcumulada").asInt()).isEqualTo(15);
		assertThat(exceso.path("cantidadPendiente").asInt()).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM detalles_recepcion WHERE articulo_id=?", Integer.class, articulo))
				.isEqualTo(3);
	}

	@Test
	void contabilizacionRechazaDuplicadosHistoricosSinBorrarEntradas() throws Exception {
		String area = altaArea("Área de recepción histórica fraccionada");
		var inventario = usuarioDeArea("inventario-fracciones-recepcion", area, "INVENTARIO");
		UUID articulo = UUID.randomUUID(), almacen = UUID.randomUUID(), recepcion = UUID.randomUUID(), detalle = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, false)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO recepciones (id, area_id) VALUES (?, ?)", recepcion, UUID.fromString(area));
		jdbc.update("""
				INSERT INTO detalles_recepcion (id, recepcion_id, articulo_id, cantidad, condicion)
				VALUES (?, ?, ?, 4, 'CONFORME')
				""", detalle, recepcion, articulo);
		jdbc.update("""
				INSERT INTO movimientos_inventario (id, tipo, almacen_id, articulo_id, detalle_recepcion_id, cantidad)
				VALUES (?, 'ENTRADA', ?, ?, ?, 2), (?, 'ENTRADA', ?, ?, ?, 2)
				""", UUID.randomUUID(), almacen, articulo, detalle, UUID.randomUUID(), almacen, articulo, detalle);

		enviarAlta("detalles-recepcion/" + detalle + "/contabilizacion",
				"{\"almacenId\":\"%s\"}".formatted(almacen), inventario).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT sum(cantidad) FROM movimientos_inventario WHERE detalle_recepcion_id=?",
				java.math.BigDecimal.class, detalle)).isEqualByComparingTo("4");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE detalle_recepcion_id=?", Integer.class,
				detalle)).isEqualTo(2);
	}


	@Test
	void escriturasDeRecepcionRevalidanElAreaDespuesDeEsperar() throws Exception {
		String area = altaArea("Área inicial de la recepción concurrente");
		var inventario = usuarioDeArea("inventario-recepcion-en-espera", area, "INVENTARIO");
		UUID proveedor = UUID.randomUUID(), articulo = UUID.randomUUID(), almacen = UUID.randomUUID();
		UUID recepcion = UUID.randomUUID(), detalle = UUID.randomUUID();
		jdbc.update("INSERT INTO proveedores (id, activo) VALUES (?, true)", proveedor);
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, false)", articulo);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO recepciones (id, proveedor_id, area_id) VALUES (?, ?, ?)",
				recepcion, proveedor, UUID.fromString(area));
		jdbc.update("""
				INSERT INTO detalles_recepcion (id, recepcion_id, articulo_id, cantidad, condicion)
				VALUES (?, ?, ?, 4, 'CONFORME')
				""", detalle, recepcion, articulo);
		try (var conexion = dataSource.getConnection(); var ejecutor = Executors.newFixedThreadPool(2)) {
			conexion.setAutoCommit(false);
			int bloqueador;
			try (var sentencia = conexion.prepareStatement("""
					UPDATE recepciones SET area_id = ? WHERE id = ? RETURNING pg_backend_pid()
					""")) {
				sentencia.setObject(1, UUID.fromString(areaPruebas));
				sentencia.setObject(2, recepcion);
				try (var filas = sentencia.executeQuery()) {
					assertThat(filas.next()).isTrue();
					bloqueador = filas.getInt(1);
				}
			}
			try {
				var alta = ejecutor.submit(() -> enviarAlta("detalles-recepcion", """
						{"recepcionId":"%s","articuloId":"%s","cantidad":1,"condicion":"CONFORME","claveOperacion":"%s"}
						""".formatted(recepcion, articulo, UUID.randomUUID()), inventario).andReturn().getResponse().getStatus());
				int pidAlta = esperarBloqueoPostgresql(bloqueador, "recepciones");
				var contabilizacion = ejecutor.submit(() -> enviarAlta("detalles-recepcion/" + detalle + "/contabilizacion",
						"{\"almacenId\":\"%s\"}".formatted(almacen), inventario).andReturn().getResponse().getStatus());
				esperarBloqueoPostgresql(pidAlta, "recepciones");
				conexion.commit();
				assertThat(alta.get(10, TimeUnit.SECONDS)).isEqualTo(404);
				assertThat(contabilizacion.get(10, TimeUnit.SECONDS)).isEqualTo(404);
			} finally {
				conexion.rollback();
			}
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM detalles_recepcion WHERE recepcion_id=?", Integer.class, recepcion))
				.isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE detalle_recepcion_id=?", Integer.class, detalle))
				.isZero();
	}
	@Test
	void recuperarAreaNoMezclaArticulosNiCantidadesDeCompra() throws Exception {
		String area = altaArea("Área de compras con historial");
		var inventario = usuarioDeArea("inventario-compra-historica-coherente", area, "INVENTARIO");
		var admin = user("administrador");
		UUID proveedor = UUID.randomUUID(), piezas = UUID.randomUUID(), kilos = UUID.randomUUID();
		UUID historica = UUID.randomUUID(), detalleHistorico = UUID.randomUUID();
		jdbc.update("INSERT INTO proveedores (id, activo) VALUES (?, true)", proveedor);
		jdbc.update("""
				INSERT INTO articulos (id, activo, requiere_lote, unidad)
				VALUES (?, true, false, 'ud'), (?, true, false, 'kg')
				""", piezas, kilos);
		String compra = """
				{"proveedorId":"%s","areaId":"%s","referenciaCompra":"OC-A"}
				""".formatted(proveedor, area);
		String recepcion = altaComo("recepciones", compra, inventario).path("id").asText();
		String datosDetalle = """
				{"recepcionId":"%s","articuloId":"%s","cantidad":%d,"cantidadEsperada":10,
				 "referenciaLineaCompra":"1","condicion":"CONFORME","claveOperacion":"%s"}
				""";
		String parcial = altaComo("detalles-recepcion", datosDetalle.formatted(recepcion, piezas, 4, UUID.randomUUID()),
				inventario).path("id").asText();
		jdbc.update("INSERT INTO recepciones (id, proveedor_id, referencia_compra) VALUES (?, ?, ?)",
				historica, proveedor, "ＯＣ-A\u200B");
		jdbc.update("""
				INSERT INTO detalles_recepcion
				(id, recepcion_id, articulo_id, cantidad, cantidad_esperada, referencia_linea_compra)
				VALUES (?, ?, ?, 6, 10, ?)
				""", detalleHistorico, historica, kilos, "１\u200B");
		String asignacion = "{\"areaId\":\"%s\",\"justificacion\":\"Constancia del almacén\"}".formatted(area);
		String ruta = "/api/v1/recepciones/{id}/area-historica";
		mvc.perform(put(ruta, historica).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(asignacion)).andExpect(status().isConflict());

		jdbc.update("UPDATE detalles_recepcion SET articulo_id = ?, cantidad_esperada = 12 WHERE id = ?",
				piezas, detalleHistorico);
		mvc.perform(put(ruta, historica).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(asignacion)).andExpect(status().isConflict());
		jdbc.update("UPDATE detalles_recepcion SET cantidad_esperada = 10, cantidad = 7 WHERE id = ?", detalleHistorico);
		mvc.perform(put(ruta, historica).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(asignacion)).andExpect(status().isConflict());

		jdbc.update("UPDATE detalles_recepcion SET observaciones = ? WHERE id = ?", "\u0301", detalleHistorico);
		mvc.perform(put(ruta, historica).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(asignacion)).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("SELECT area_id FROM recepciones WHERE id = ?", UUID.class, historica)).isNull();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria_cambios WHERE registro_id = ?", Integer.class, historica))
				.isZero();
		mvc.perform(get("/api/v1/detalles-recepcion/{id}", parcial).with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.cantidadRecibidaAcumulada").value(4))
				.andExpect(jsonPath("$.cantidadPendiente").value(6));
		var siguiente = altaComo("detalles-recepcion", datosDetalle.formatted(recepcion, piezas, 2, UUID.randomUUID()), inventario);
		assertThat(siguiente.path("cantidadPendiente").asInt()).isEqualTo(4);

		jdbc.update("UPDATE detalles_recepcion SET cantidad = 4 WHERE id = ?", detalleHistorico);
		mvc.perform(put(ruta, historica).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(asignacion)).andExpect(status().isOk()).andExpect(jsonPath("$.areaId").value(area));
		mvc.perform(get("/api/v1/detalles-recepcion/{id}", parcial).with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.cantidadRecibidaAcumulada").value(10))
				.andExpect(jsonPath("$.cantidadPendiente").value(0));
		UUID sobreentrega = UUID.randomUUID();
		jdbc.update("INSERT INTO recepciones (id, proveedor_id, referencia_compra) VALUES (?, ?, 'OC-A')",
				sobreentrega, proveedor);
		jdbc.update("""
				INSERT INTO detalles_recepcion
				(id, recepcion_id, articulo_id, cantidad, cantidad_esperada, referencia_linea_compra, observaciones)
				VALUES (?, ?, ?, 1, 10, '1', 'Proveedor acreditó una pieza adicional')
				""", UUID.randomUUID(), sobreentrega, piezas);
		mvc.perform(put(ruta, sobreentrega).with(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(asignacion)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/detalles-recepcion/{id}", parcial).with(inventario))
				.andExpect(status().isOk()).andExpect(jsonPath("$.cantidadRecibidaAcumulada").value(11));
	}

	@Test
	void contabilizacionSoloRecuperaUnaEntradaHistoricaCompatible() throws Exception {
		String area = altaArea("Área de entradas históricas compatibles");
		var inventario = usuarioDeArea("inventario-entrada-historica-compatible", area, "INVENTARIO");
		UUID articulo = UUID.randomUUID(), distinto = UUID.randomUUID(), almacen = UUID.randomUUID();
		UUID recepcion = UUID.randomUUID(), detalle = UUID.randomUUID(), entrada = UUID.randomUUID();
		UUID lote = UUID.randomUUID(), otroLote = UUID.randomUUID();
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, true), (?, true, false)",
				articulo, distinto);
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", almacen);
		jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) VALUES (?, ?, ?), (?, ?, ?)",
				lote, articulo, UUID.fromString(area), otroLote, articulo, UUID.fromString(area));
		jdbc.update("INSERT INTO recepciones (id, area_id) VALUES (?, ?)", recepcion, UUID.fromString(area));
		jdbc.update("""
				INSERT INTO detalles_recepcion (id, recepcion_id, articulo_id, lote_id, cantidad, condicion)
				VALUES (?, ?, ?, ?, 4, 'CONFORME')
				""", detalle, recepcion, articulo, lote);
		jdbc.update("""
				INSERT INTO movimientos_inventario (id,tipo,almacen_id,articulo_id,detalle_recepcion_id,cantidad)
				VALUES (?, 'ENTRADA', ?, ?, ?, 4)
				""", entrada, almacen, distinto, detalle);
		String ruta = "detalles-recepcion/" + detalle + "/contabilizacion";
		String destino = "{\"almacenId\":\"%s\"}".formatted(almacen);
		enviarAlta(ruta, destino, inventario).andExpect(status().isConflict());
		jdbc.update("UPDATE movimientos_inventario SET articulo_id = ?, lote_id = ?, cantidad = 2 WHERE id = ?",
				articulo, lote, entrada);
		enviarAlta(ruta, destino, inventario).andExpect(status().isConflict());
		jdbc.update("UPDATE movimientos_inventario SET lote_id = ?, cantidad = 4 WHERE id = ?", otroLote, entrada);
		enviarAlta(ruta, destino, inventario).andExpect(status().isConflict());
		jdbc.update("UPDATE movimientos_inventario SET lote_id = ? WHERE id = ?", lote, entrada);
		enviarAlta(ruta, destino, inventario).andExpect(status().isOk()).andExpect(jsonPath("$.movimientoId").value(entrada.toString()));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE detalle_recepcion_id = ?",
				Integer.class, detalle)).isEqualTo(1);
	}

	@Test
	void recepcionAjenaRechazaAltaSinEsperarLaFilaBloqueada() throws Exception {
		var ajeno = usuarioDeArea("inventario-ajeno-con-recepcion-bloqueada", areaPruebas, "INVENTARIO");
		UUID area = UUID.fromString(altaArea("Área de la recepción bloqueada"));
		UUID recepcion = UUID.randomUUID();
		jdbc.update("INSERT INTO recepciones (id, area_id) VALUES (?, ?)", recepcion, area);
		try (var conexion = dataSource.getConnection(); var ejecutor = Executors.newSingleThreadExecutor()) {
			conexion.setAutoCommit(false);
			try {
				try (var sentencia = conexion.prepareStatement("SELECT id FROM recepciones WHERE id = ? FOR UPDATE")) {
					sentencia.setObject(1, recepcion);
					sentencia.executeQuery().close();
				}
				var alta = ejecutor.submit(() -> enviarAlta("detalles-recepcion", """
						{"recepcionId":"%s","articuloId":"%s","cantidad":1,"condicion":"CONFORME","claveOperacion":"%s"}
						""".formatted(recepcion, UUID.randomUUID(), UUID.randomUUID()), ajeno).andReturn().getResponse().getStatus());
				assertThat(alta.get(5, TimeUnit.SECONDS)).isEqualTo(404);
			} finally {
				conexion.rollback();
			}
		}
	}

	@Test
	void reubicarRecepcionYRegistrarEntregaCompartenLaValidacionConcurrente() throws Exception {
		String area = altaArea("Área de compras con regularización concurrente");
		var inventario = usuarioDeArea("inventario-compra-concurrente-con-legado", area, "INVENTARIO");
		UUID proveedor = UUID.randomUUID(), articulo = UUID.randomUUID(), distinto = UUID.randomUUID();
		UUID recepcion = UUID.randomUUID(), historica = UUID.randomUUID();
		jdbc.update("INSERT INTO proveedores (id, activo) VALUES (?, true)", proveedor);
		jdbc.update("INSERT INTO articulos (id, activo, requiere_lote) VALUES (?, true, false), (?, true, false)", articulo, distinto);
		jdbc.update("INSERT INTO recepciones (id, proveedor_id, referencia_compra, area_id) VALUES (?, ?, 'OC-RACE', ?), (?, ?, 'OC-RACE', NULL)",
				recepcion, proveedor, UUID.fromString(area), historica, proveedor);
		jdbc.update("""
				INSERT INTO detalles_recepcion
				(id, recepcion_id, articulo_id, cantidad, cantidad_esperada, referencia_linea_compra)
				VALUES (?, ?, ?, 4, 10, '1')
				""", UUID.randomUUID(), historica, distinto);
		CyclicBarrier barrera = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var alta = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return enviarAlta("detalles-recepcion", """
						{"recepcionId":"%s","articuloId":"%s","cantidad":6,"cantidadEsperada":10,
						 "referenciaLineaCompra":"1","condicion":"CONFORME","claveOperacion":"%s"}
						""".formatted(recepcion, articulo, UUID.randomUUID()), inventario).andReturn().getResponse().getStatus();
			});
			var asignacion = ejecutor.submit(() -> {
				barrera.await(10, TimeUnit.SECONDS);
				return mvc.perform(put("/api/v1/recepciones/{id}/area-historica", historica)
						.with(user("administrador")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"areaId\":\"%s\",\"justificacion\":\"Constancia del almacén\"}".formatted(area)))
						.andReturn().getResponse().getStatus();
			});
			int estadoAlta = alta.get(15, TimeUnit.SECONDS);
			int estadoAsignacion = asignacion.get(15, TimeUnit.SECONDS);
			assertThat(List.of(estadoAlta, estadoAsignacion)).isIn(List.of(201, 409), List.of(409, 200));
		}
		assertThat(jdbc.queryForObject("""
				SELECT count(DISTINCT d.articulo_id) FROM detalles_recepcion d JOIN recepciones r ON r.id = d.recepcion_id
				WHERE r.area_id = ? AND r.proveedor_id = ? AND r.referencia_compra = 'OC-RACE'
				""", Integer.class, UUID.fromString(area), proveedor)).isEqualTo(1);
	}


	private UUID recibirDanado(LoteCalidadPrueba caso, int cantidad) {
		UUID recepcion = UUID.randomUUID(), detalle = UUID.randomUUID();
		jdbc.update("INSERT INTO recepciones (id, area_id) SELECT ?, area_id FROM lotes WHERE id = ?", recepcion, caso.lote());
		jdbc.update("""
				INSERT INTO detalles_recepcion (id, recepcion_id, articulo_id, lote_id, cantidad, condicion)
				VALUES (?, ?, ?, ?, ?, 'DANADO')
				""", detalle, recepcion, caso.articulo(), caso.lote(), cantidad);
		jdbc.update("""
				INSERT INTO movimientos_inventario (id, tipo, articulo_id, almacen_id, lote_id, detalle_recepcion_id, cantidad)
				VALUES (?, 'ENTRADA', ?, ?, ?, ?, ?)
				""", UUID.randomUUID(), caso.articulo(), caso.almacen(), caso.lote(), detalle, cantidad);
		return detalle;
	}

	private void recibirConforme(LoteCalidadPrueba caso, UUID anterior, int cantidad) throws Exception {
		UUID recepcion = jdbc.queryForObject("SELECT recepcion_id FROM detalles_recepcion WHERE id = ?", UUID.class, anterior);
		var datos = """
				{"recepcionId":"%s","articuloId":"%s","loteId":"%s","cantidad":%d,"condicion":"CONFORME","claveOperacion":"%s"}
				""".formatted(recepcion, caso.articulo(), caso.lote(), cantidad, UUID.randomUUID());
		var detalle = altaComo("detalles-recepcion", datos, caso.inventario()).path("id").asText();
		enviarAlta("detalles-recepcion/" + detalle + "/contabilizacion",
				"{\"almacenId\":\"%s\"}".formatted(caso.almacen()), caso.inventario()).andExpect(status().isOk());
	}

	@Test
	void recepcionNetaConSalidaVinculadaYDevolucionPorOrigen() throws Exception {
		var caso = prepararCalidadLote("neta", false, 0);
		UUID detalle = recibirDanado(caso, 4), salida = UUID.randomUUID();
		comprobarSaldoCalidad(caso, 4, 4, 0);
		jdbc.update("""
				INSERT INTO movimientos_inventario (id, tipo, articulo_id, almacen_id, lote_id, detalle_recepcion_id, cantidad)
				VALUES (?, 'SALIDA', ?, ?, ?, ?, 4)
				""", salida, caso.articulo(), caso.almacen(), caso.lote(), detalle);
		recibirConforme(caso, detalle, 6);
		comprobarSaldoCalidad(caso, 6, 0, 6);
		String devolver = agregarCampo(datosMovimiento("DEVOLUCION", caso.articulo(), caso.almacen(), caso.lote(),
				2, UUID.randomUUID()), "movimientoOrigenId", salida.toString());
		altaComo("movimientos-inventario", devolver, caso.inventario());
		comprobarSaldoCalidad(caso, 8, 2, 6);
		altaComo("movimientos-inventario", salidaCalidad(caso, 6), caso.inventario());
		comprobarSaldoCalidad(caso, 2, 2, 0);
	}

	@Test
	void recepcionNetaPermiteSoloElDescarteAutorizadoYConservaLaEntregaPosterior() throws Exception {
		var caso = prepararCalidadLote("descarte-danado", false, 0);
		UUID detalle = recibirDanado(caso, 4);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 4, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		comprobarSaldoCalidad(caso, 4, 4, 0);
		enviarAlta("movimientos-inventario", salidaCalidad(caso, 1), caso.inventario()).andExpect(status().isConflict());
		enviarAlta("disposiciones-lote", agregarCampo(datosDisposicionCalidad(bloqueo, "REPROCESO", 1),
				"operacionOrdenId", caso.operacion().toString()), caso.calidad()).andExpect(status().isConflict());
		var descarte = altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "DESCARTE", 3),
				caso.calidad()).path("id").asText();
		comprobarSaldoCalidad(caso, 4, 4, 0);
		String comando = claveConfirmacionCalidad();
		var ejecutada = confirmarCalidad(descarte, comando, caso.inventario());
		assertThat(ejecutada.path("estado").asText()).isEqualTo("EJECUTADA");
		assertThat(confirmarCalidad(descarte, comando, caso.inventario())).isEqualTo(ejecutada);
		comprobarSaldoCalidad(caso, 1, 1, 0);
		recibirConforme(caso, detalle, 6);
		comprobarSaldoCalidad(caso, 7, 1, 6);
		var devolver = altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "DEVOLUCION", 1),
				caso.calidad()).path("id").asText();
		confirmarCalidad(devolver, claveConfirmacionCalidad(), caso.inventario());
		comprobarSaldoCalidad(caso, 6, 0, 6);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void recepcionNetaConfirmaDosDescartesHistoricosEnCualquierOrden(boolean primeroAntes) throws Exception {
		var caso = prepararCalidadLote("cruce-historico-" + primeroAntes, false, 6);
		UUID detalle = recibirDanado(caso, 4);
		UUID primero = UUID.randomUUID(), segundo = UUID.randomUUID();
		UUID descartePrimero = UUID.randomUUID(), descarteSegundo = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO bloqueos_lote (id, lote_id, almacen_id, cantidad, bloqueado_en)
				VALUES (?, ?, ?, 5, '2026-01-01'), (?, ?, ?, 5, '2026-01-02')
				""", primero, caso.lote(), caso.almacen(), segundo, caso.lote(), caso.almacen());
		jdbc.update("""
				INSERT INTO disposiciones_lote (id, bloqueo_id, decision, cantidad, responsable_id, decidida_en, clave_operacion)
				VALUES (?, ?, 'DESCARTE', 5, ?, CURRENT_TIMESTAMP, ?),
				       (?, ?, 'DESCARTE', 5, ?, CURRENT_TIMESTAMP, ?)
				""", descartePrimero, primero, UUID.fromString(caso.calidadId()), UUID.randomUUID(),
				descarteSegundo, segundo, UUID.fromString(caso.calidadId()), UUID.randomUUID());

		comprobarSaldoCalidad(caso, 10, 10, 0);
		var saldo = saldoCalidad(caso);
		assertThat(saldo.path("estado").asText()).isEqualTo("VERIFICADO");
		assertThat(saldo.path("deficit").decimalValue()).isEqualByComparingTo("0");
		var descartes = primeroAntes ? List.of(descartePrimero, descarteSegundo) : List.of(descarteSegundo, descartePrimero);
		int restante = 10;
		for (var descarte : descartes) {
			String comando = claveConfirmacionCalidad();
			var salida = confirmarCalidad(descarte.toString(), comando, caso.inventario());
			assertThat(salida.path("estado").asText()).isEqualTo("EJECUTADA");
			assertThat(confirmarCalidad(descarte.toString(), comando, caso.inventario())).isEqualTo(salida);
			restante -= 5;
			comprobarSaldoCalidad(caso, restante, restante, 0);
		}
		assertThat(jdbc.queryForObject("SELECT cantidad_recepcion FROM disposiciones_lote WHERE id = ?",
				java.math.BigDecimal.class, descartePrimero)).isNull();
		assertThat(jdbc.queryForObject("SELECT cantidad_recepcion FROM disposiciones_lote WHERE id = ?",
				java.math.BigDecimal.class, descarteSegundo)).isEqualByComparingTo("4");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM movimientos_inventario WHERE lote_id = ? AND tipo = 'SALIDA'",
				Integer.class, caso.lote())).isEqualTo(2);
		recibirConforme(caso, detalle, 3);
		comprobarSaldoCalidad(caso, 3, 0, 3);
	}

	@Test
	void recepcionNetaAcreditaBloqueoSinAlmacenSoloEnLaUbicacionAcreditada() throws Exception {
		var caso = prepararCalidadLote("recepcion-bloqueo-sin-almacen", false, 0);
		UUID detalle = recibirDanado(caso, 4), bloqueo = UUID.randomUUID(), descarte = UUID.randomUUID();
		// Representa el bloqueo que V45 dejó acreditado. La prueba de migración verifica ese cálculo.
		jdbc.update("""
				INSERT INTO bloqueos_lote (id, lote_id, cantidad, cantidad_recepcion, almacen_cruce_recepcion_id)
				VALUES (?, ?, 4, 4, ?)
				""", bloqueo, caso.lote(), caso.almacen());
		var inicial = saldoCalidad(caso);
		assertThat(inicial.path("bloqueoGlobalAplicable").asInt()).isEqualTo(4);
		assertThat(inicial.path("bloqueadas").asInt()).isZero();
		assertThat(inicial.path("disponibles").asInt(-1)).isZero();
		assertThat(inicial.path("deficit").asInt(-1)).isZero();
		assertThat(inicial.path("estado").asText()).isEqualTo("VERIFICADO");

		recibirConforme(caso, detalle, 6);
		var saldo = saldoCalidad(caso);
		assertThat(saldo.path("disponibles").asInt(-1)).isEqualTo(6);
		assertThat(saldo.path("deficit").asInt(-1)).isZero();
		enviarAlta("reservas-materiales", datosReservaCalidad(caso, 7), caso.inventario()).andExpect(status().isConflict());
		altaComo("reservas-materiales", datosReservaCalidad(caso, 6), caso.inventario());

		jdbc.update("""
				INSERT INTO disposiciones_lote (id, bloqueo_id, decision, cantidad, responsable_id, decidida_en, clave_operacion)
				VALUES (?, ?, 'DESCARTE', 4, ?, CURRENT_TIMESTAMP, ?)
				""", descarte, bloqueo, UUID.fromString(caso.calidadId()), UUID.randomUUID());
		enviarAlta("disposiciones-lote/" + descarte + "/confirmar", claveConfirmacionCalidad(), caso.inventario())
				.andExpect(status().isBadRequest());
		assertThat(jdbc.queryForObject("SELECT movimiento_id FROM disposiciones_lote WHERE id = ?", UUID.class, descarte))
				.isNull();
	}

	@Test
	void recepcionNetaMantieneDosAlmacenesSinVerificarYRespetaOtroLote() throws Exception {
		var caso = prepararCalidadLote("recepcion-bloqueo-ambiguo", false, 0);
		UUID segundoAlmacen = UUID.randomUUID(), loteAparte = UUID.randomUUID(), bloqueo = UUID.randomUUID();
		String area = jdbc.queryForObject("SELECT area_id::text FROM lotes WHERE id = ?", String.class, caso.lote());
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", segundoAlmacen);
		jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) VALUES (?, ?, ?::uuid)", loteAparte, caso.articulo(), area);
		recibirDanado(caso, 4);
		var otro = new LoteCalidadPrueba(caso.articulo(), segundoAlmacen, caso.lote(), caso.orden(), caso.operacion(),
				caso.calidadId(), caso.calidad(), caso.inventario(), caso.produccion(), caso.externo());
		recibirDanado(otro, 4);
		jdbc.update("INSERT INTO bloqueos_lote (id, lote_id, cantidad) VALUES (?, ?, 4)", bloqueo, caso.lote());
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", caso.articulo(), caso.almacen(),
				loteAparte, 6, UUID.randomUUID()), caso.inventario());
		String ruta = "/api/v1/existencias-inventario?loteId=";
		for (var partida : List.of(caso, otro)) {
			var saldo = saldoDe(consultarExistencias(ruta + caso.lote() + "&almacenId=" + partida.almacen(),
					caso.inventario()), caso.articulo(), "LOTE");
			assertThat(saldo.path("bloqueadas").asInt()).isEqualTo(4);
			assertThat(saldo.path("bloqueoGlobalAplicable").asInt()).isEqualTo(4);
			assertThat(saldo.path("estado").asText()).isEqualTo("NO_VERIFICADO");
			assertThat(saldo.path("disponibles").isNull()).isTrue();
			assertThat(saldo.path("deficit").isNull()).isTrue();
			assertThat(saldo.path("minimoGarantizado").asInt(-1)).isZero();
			enviarAlta("reservas-materiales", datosReservaCalidad(partida, 1), caso.inventario())
					.andExpect(status().isConflict());
		}
		var intacto = saldoDe(consultarExistencias(ruta + loteAparte, caso.inventario()), caso.articulo(), "LOTE");
		assertThat(intacto.path("estado").asText()).isEqualTo("VERIFICADO");
		assertThat(intacto.path("disponibles").asInt(-1)).isEqualTo(6);
		assertThat(intacto.path("deficit").asInt(-1)).isZero();
		altaComo("reservas-materiales", datosReservaCalidad(caso, 6)
				.replace(caso.lote().toString(), loteAparte.toString()), caso.inventario());
	}

	@Test
	void recepcionNetaEjecutaUnDescarteYaPendienteSinIgnorarLasReservas() throws Exception {
		var caso = prepararCalidadLote("pendiente-recepcion", false, 0);
		UUID detalle = recibirDanado(caso, 4), bloqueo = UUID.randomUUID(), descarte = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO bloqueos_lote (id, lote_id, almacen_id, cantidad)
				VALUES (?, ?, ?, 4)
				""", bloqueo, caso.lote(), caso.almacen());
		jdbc.update("""
				INSERT INTO disposiciones_lote (id, bloqueo_id, decision, cantidad, responsable_id, decidida_en, clave_operacion)
				VALUES (?, ?, 'DESCARTE', 4, ?, CURRENT_TIMESTAMP, ?)
				""", descarte, bloqueo, UUID.fromString(caso.calidadId()), UUID.randomUUID());
		comprobarSaldoCalidad(caso, 4, 4, 0);
		UUID reserva = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO reservas_materiales (id, articulo_id, almacen_id, lote_id, orden_id, cantidad, estado)
				VALUES (?, ?, ?, ?, ?, 1, 'ACTIVA')
				""", reserva, caso.articulo(), caso.almacen(), caso.lote(), caso.orden());
		String comando = claveConfirmacionCalidad();
		enviarAlta("disposiciones-lote/" + descarte + "/confirmar", comando, caso.inventario())
				.andExpect(status().isConflict());
		jdbc.update("UPDATE reservas_materiales SET estado='LIBERADA' WHERE id=?", reserva);
		var salida = confirmarCalidad(descarte.toString(), comando, caso.inventario());
		assertThat(salida.path("estado").asText()).isEqualTo("EJECUTADA");
		assertThat(confirmarCalidad(descarte.toString(), comando, caso.inventario())).isEqualTo(salida);
		comprobarSaldoCalidad(caso, 0, 0, 0);
		recibirConforme(caso, detalle, 6);
		comprobarSaldoCalidad(caso, 6, 0, 6);
	}

	@Test
	void recepcionNetaAnularOLiberarElBloqueoNoDesbloqueaLaRecepcion() throws Exception {
		var caso = prepararCalidadLote("anulacion-recepcion", false, 0);
		recibirDanado(caso, 4);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 4, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		String descarte = altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "DESCARTE", 4),
				caso.calidad()).path("id").asText();
		enviarAlta("disposiciones-lote/" + descarte + "/anular", datosAjusteCalidad(), caso.calidad()).andExpect(status().isOk());
		enviarAlta("disposiciones-lote/" + descarte + "/confirmar", claveConfirmacionCalidad(), caso.inventario())
				.andExpect(status().isConflict());
		altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "LIBERACION", 4), caso.calidad());
		comprobarSaldoCalidad(caso, 4, 4, 0);
		enviarAlta("reservas-materiales", datosReservaCalidad(caso, 1), caso.inventario()).andExpect(status().isConflict());
	}

	@Test
	void recepcionNetaUnDescarteIndependienteNoLiberaElDanadoDelMismoLote() throws Exception {
		var caso = prepararCalidadLote("independiente", false, 6);
		recibirDanado(caso, 4);
		String bloqueo = altaComo("bloqueos-lote", datosBloqueoCalidad(caso, 4, UUID.randomUUID(), "\"RESERVA\""),
				caso.calidad()).path("id").asText();
		comprobarSaldoCalidad(caso, 10, 8, 2);
		String descarte = altaComo("disposiciones-lote", datosDisposicionCalidad(bloqueo, "DESCARTE", 4),
				caso.calidad()).path("id").asText();
		confirmarCalidad(descarte, claveConfirmacionCalidad(), caso.inventario());
		comprobarSaldoCalidad(caso, 6, 4, 2);
	}

	@Test
	void recepcionDanadaHistoricaRestringeSoloLaPartidaYReduceElSaldoGlobal() throws Exception {
		var caso = prepararCalidadLote("recepcion-danada-historica", false);
		var inventario = caso.inventario();
		UUID area = jdbc.queryForObject("SELECT area_id FROM lotes WHERE id=?", UUID.class, caso.lote());
		UUID recepcion = UUID.randomUUID(), detalle = UUID.randomUUID(), loteDanado = UUID.randomUUID();
		jdbc.update("INSERT INTO lotes (id, articulo_id, area_id) VALUES (?, ?, ?)", loteDanado, caso.articulo(), area);
		jdbc.update("INSERT INTO recepciones (id, area_id) VALUES (?, ?)", recepcion, area);
		jdbc.update("""
				INSERT INTO detalles_recepcion (id, recepcion_id, articulo_id, lote_id, cantidad, condicion)
				VALUES (?, ?, ?, ?, 4, 'DANADO')
				""", detalle, recepcion, caso.articulo(), loteDanado);
		jdbc.update("""
				INSERT INTO movimientos_inventario (id, tipo, articulo_id, almacen_id, lote_id, detalle_recepcion_id, cantidad)
				VALUES (?, 'ENTRADA', ?, ?, ?, ?, 2), (?, 'DEVOLUCION', ?, ?, ?, ?, 2)
				""", UUID.randomUUID(), caso.articulo(), caso.almacen(), loteDanado, detalle,
				UUID.randomUUID(), caso.articulo(), caso.almacen(), loteDanado, detalle);

		String consulta = "/api/v1/existencias-inventario?loteId=" + loteDanado;
		for (String uso : List.of("RESERVA", "CONSUMO_PRODUCCION", "CONSUMO_MANTENIMIENTO", "SALIDA_GENERAL")) {
			var saldo = saldoDe(consultarExistencias(consulta + "&uso=" + uso, inventario), caso.articulo(), "LOTE");
			assertThat(saldo.path("existentes").asInt()).isEqualTo(4);
			assertThat(saldo.path("bloqueadas").asInt()).isEqualTo(4);
			assertThat(saldo.path("disponibles").asInt()).isZero();
		}
		assertThat(saldoCalidad(caso).path("disponibles").asInt()).isEqualTo(100);
		enviarAlta("movimientos-inventario",
				datosMovimiento("SALIDA", caso.articulo(), caso.almacen(), loteDanado, 1, UUID.randomUUID()), inventario)
				.andExpect(status().isConflict());
		String reservaSinLote = """
				{"articuloId":"%s","almacenId":"%s","ordenId":"%s","cantidad":%d,"estado":"ACTIVA"}
				""";
		enviarAlta("reservas-materiales", reservaSinLote.formatted(caso.articulo(), caso.almacen(), caso.orden(), 101),
				inventario).andExpect(status().isConflict());
		altaComo("reservas-materiales", reservaSinLote.formatted(caso.articulo(), caso.almacen(), caso.orden(), 100), inventario);
	}

	@Test
	void reposicionConYSinOrdenQuedaPendienteEnSuArea() throws Exception {
		var caso = prepararCalidadLote("reposicion-alta", false, 0);
		String base = """
				{"articuloId":"%s","cantidad":2.5,"motivo":"  Bajo mínimo  "}
				""".formatted(caso.articulo()).strip();
		var sesion = deserializar(mvc.perform(get("/api/v1/sesion").with(caso.inventario())).andExpect(status().isOk()));
		var libre = altaComo("solicitudes-reposicion", base, caso.inventario());
		assertThat(libre.path("solicitanteId").asText()).isEqualTo(sesion.path("usuarioId").asText());
		assertThat(libre.path("creadaEn").asText()).isNotBlank();
		assertThat(libre.path("estado").asText()).isEqualTo("PENDIENTE");
		assertThat(libre.path("motivo").asText()).isEqualTo("Bajo mínimo");
		assertThat(libre.path("cantidad").asDouble()).isEqualTo(2.5);
		String conOrden = agregarCampo(base, "ordenId", caso.orden().toString());
		var vinculada = altaComo("solicitudes-reposicion", conOrden, caso.inventario());
		assertThat(vinculada.path("ordenId").asText()).isEqualTo(caso.orden().toString());
		assertThat(vinculada.path("areaId").asText()).isEqualTo(libre.path("areaId").asText()).isNotBlank();
		var lista = deserializar(mvc.perform(get("/api/v1/solicitudes-reposicion").with(caso.inventario()))
				.andExpect(status().isOk()));
		assertThat(lista.path("content").size()).isEqualTo(2);
		for (String invalida : new String[]{base.replace("2.5", "0"), base.replace("2.5", "-1"),
				base.replace("Bajo mínimo", "\u200B"), base.replace("\"" + caso.articulo() + "\"", "null")}) {
			enviarAlta("solicitudes-reposicion", invalida, caso.inventario()).andExpect(status().isBadRequest());
		}
		var otro = prepararCalidadLote("reposicion-otra", false, 0);
		enviarAlta("solicitudes-reposicion", conOrden.replace(caso.articulo().toString(), otro.articulo().toString()),
				caso.inventario()).andExpect(status().isBadRequest());
		enviarAlta("solicitudes-reposicion", conOrden, otro.inventario()).andExpect(status().isForbidden());
		enviarAlta("solicitudes-reposicion", agregarCampo(base, "areaId", libre.path("areaId").asText()),
				otro.inventario()).andExpect(status().isForbidden());
		enviarAlta("solicitudes-reposicion", base, caso.calidad()).andExpect(status().isForbidden());
	}

	@Test
	void reposicionExigeJustificacionYProtegeLaDecision() throws Exception {
		var caso = prepararCalidadLote("reposicion-rechazo", false, 0);
		var solicitud = altaComo("solicitudes-reposicion", """
				{"articuloId":"%s","cantidad":6,"motivo":"Faltante","ordenId":"%s"}
				""".formatted(caso.articulo(), caso.orden()), caso.inventario());
		String ruta = "solicitudes-reposicion/" + solicitud.path("id").asText();
		String destino = ruta + "/decision";
		String aprobar = "{\"decision\":\"APROBAR\"}";
		var ajeno = usuarioDeArea("inventario-ajeno-reposicion", altaArea("Externa reposición"), "INVENTARIO");
		mvc.perform(get("/api/v1/" + ruta).with(ajeno)).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/" + ruta).with(caso.calidad())).andExpect(status().isForbidden());
		enviarAlta(destino, aprobar, ajeno).andExpect(status().isForbidden());
		enviarAlta(destino, aprobar, caso.calidad()).andExpect(status().isForbidden());
		for (String invalida : new String[]{"{}", "{\"decision\":\"RECHAZAR\"}",
				"{\"decision\":\"RECHAZAR\",\"justificacion\":\"\u200B\"}"}) {
			enviarAlta(destino, invalida, caso.inventario()).andExpect(status().isBadRequest());
		}
		var responsable = usuarioDeArea("responsable-reposicion", solicitud.path("areaId").asText(), "INVENTARIO");
		var sesion = deserializar(mvc.perform(get("/api/v1/sesion").with(responsable)).andExpect(status().isOk()));
		enviarAlta(destino, """
				{"decision":"RECHAZAR","justificacion":"  Pedido en tránsito  "}
				""", responsable).andExpect(status().isOk());
		enviarAlta(destino, aprobar, caso.inventario()).andExpect(status().isConflict());
		var finalizada = deserializar(mvc.perform(get("/api/v1/" + ruta).with(caso.inventario())).andExpect(status().isOk()));
		assertThat(finalizada.path("estado").asText()).isEqualTo("RECHAZADA");
		assertThat(finalizada.path("decision").asText()).isEqualTo("RECHAZAR");
		assertThat(finalizada.path("justificacion").asText()).isEqualTo("Pedido en tránsito");
		assertThat(finalizada.path("decididoPor").asText()).isEqualTo(sesion.path("usuarioId").asText());
		assertThat(finalizada.path("decididoEn").asText()).isNotBlank();
	}

	@Test
	void reposicionAdmiteUnaSolaAprobacionConcurrente() throws Exception {
		var caso = prepararCalidadLote("reposicion-concurrente", false, 0);
		var solicitud = altaComo("solicitudes-reposicion", """
				{"articuloId":"%s","cantidad":1,"motivo":"Faltante"}
				""".formatted(caso.articulo()), caso.inventario());
		String ruta = "solicitudes-reposicion/" + solicitud.path("id").asText();
		var inicio = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			Callable<Integer> aprobar = () -> {
				inicio.await(10, TimeUnit.SECONDS);
				return enviarAlta(ruta + "/decision", "{\"decision\":\"APROBAR\"}", caso.inventario())
						.andReturn().getResponse().getStatus();
			};
			var a = ejecutor.submit(aprobar);
			var b = ejecutor.submit(aprobar);
			assertThat(java.util.List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(200, 409);
		}
		var resultado = deserializar(mvc.perform(get("/api/v1/" + ruta).with(caso.inventario())).andExpect(status().isOk()));
		assertThat(resultado.path("estado").asText()).isEqualTo("APROBADA");
		assertThat(resultado.path("decision").asText()).isEqualTo("APROBAR");
	}

	@Test
	@org.springframework.transaction.annotation.Transactional
	void reposicionHistoricaSinSolicitanteNiFechaRequiereConciliacion() throws Exception {
		var caso = prepararCalidadLote("reposicion-historica", false, 0);
		UUID id = UUID.randomUUID();
		insertarReposicionesHistoricas(() -> jdbc.update("""
				INSERT INTO solicitudes_reposicion (id, articulo_id, cantidad, motivo, orden_id, estado)
				VALUES (?, ?, 3, 'Nivel bajo', ?, 'PENDIENTE')
				""", id, caso.articulo(), caso.orden()));

		String ruta = "solicitudes-reposicion/" + id;
		var lista = deserializar(mvc.perform(get("/api/v1/solicitudes-reposicion").with(caso.inventario()))
				.andExpect(status().isOk()));
		var detalle = deserializar(mvc.perform(get("/api/v1/" + ruta).with(caso.inventario())).andExpect(status().isOk()));
		assertThat(lista.path("content").get(0)).isEqualTo(detalle);
		assertThat(detalle.path("estado").asText()).isEqualTo("PENDIENTE_CONCILIACION");
		String mensaje = detalle.path("mensajeConciliacion").asText();
		assertThat(mensaje).contains("solicitante", "fecha de creación");
		for (String datos : new String[]{"{\"decision\":\"APROBAR\"}",
				"{\"decision\":\"RECHAZAR\",\"justificacion\":\"Pedido duplicado\"}"}) {
			var problema = deserializar(enviarAlta(ruta + "/decision", datos, caso.inventario())
					.andExpect(status().isConflict()));
			assertThat(problema.path("detail").asText()).isEqualTo(mensaje);
		}
		assertThat(jdbc.queryForObject("""
				SELECT estado = 'PENDIENTE' AND decision IS NULL AND decidido_en IS NULL AND decidido_por IS NULL
				    AND solicitante_id IS NULL AND creada_en IS NULL FROM solicitudes_reposicion WHERE id = ?
				""", Boolean.class, id)).isTrue();
	}

	@Test
	@org.springframework.transaction.annotation.Transactional
	void reposicionHistoricaNoFinitaNoImpideConsultarNiResolverLaValida() throws Exception {
		var caso = prepararCalidadLote("reposicion-no-finita", false, 0);
		var valida = altaComo("solicitudes-reposicion", """
				{"articuloId":"%s","cantidad":2.75,"motivo":"Nivel bajo","ordenId":"%s"}
				""".formatted(caso.articulo(), caso.orden()), caso.inventario());
		UUID idValida = UUID.fromString(valida.path("id").asText());
		insertarReposicionesHistoricas(() -> jdbc.update("""
				INSERT INTO solicitudes_reposicion
				    (id, articulo_id, cantidad, motivo, orden_id, solicitante_id, creada_en, estado)
				SELECT gen_random_uuid(), articulo_id, especial::numeric, motivo, orden_id, solicitante_id, creada_en, estado
				FROM solicitudes_reposicion CROSS JOIN unnest(ARRAY['NaN','Infinity','-Infinity']) AS valores(especial)
				WHERE id = ?
				""", idValida));

		var lista = deserializar(mvc.perform(get("/api/v1/solicitudes-reposicion").with(caso.inventario()))
				.andExpect(status().isOk())).path("content");
		assertThat(lista.size()).isEqualTo(4);
		var especiales = new java.util.ArrayList<String>();
		for (var fila : lista) {
			String ruta = "solicitudes-reposicion/" + fila.path("id").asText();
			if (idValida.toString().equals(fila.path("id").asText())) {
				assertThat(fila.path("cantidad").asDouble()).isEqualTo(2.75);
				assertThat(fila.path("cantidadNoFinita").isNull()).isTrue();
				assertThat(fila.path("estado").asText()).isEqualTo("PENDIENTE");
				continue;
			}
			var detalle = deserializar(mvc.perform(get("/api/v1/" + ruta).with(caso.inventario()))
					.andExpect(status().isOk()));
			assertThat(detalle).isEqualTo(fila);
			assertThat(fila.path("cantidad").isNull()).isTrue();
			String original = fila.path("cantidadNoFinita").asText();
			especiales.add(original);
			assertThat(fila.path("estado").asText()).isEqualTo("PENDIENTE_CONCILIACION");
			assertThat(fila.path("mensajeConciliacion").asText()).contains("cantidad", original);
			enviarAlta(ruta + "/decision", "{\"decision\":\"APROBAR\"}", caso.inventario())
					.andExpect(status().isConflict());
			assertThat(jdbc.queryForObject("SELECT cantidad::text FROM solicitudes_reposicion WHERE id = ?",
					String.class, UUID.fromString(fila.path("id").asText()))).isEqualTo(original);
		}
		assertThat(especiales).containsExactlyInAnyOrder("NaN", "Infinity", "-Infinity");
		enviarAlta("solicitudes-reposicion/" + idValida + "/decision", "{\"decision\":\"APROBAR\"}", caso.inventario())
				.andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("APROBADA"));
	}

	private void insertarReposicionesHistoricas(Runnable insertar) {
		// Reproducir el registro previo a V46 y restaurar su CHECK NOT VALID antes de consultar la API.
		String control = jdbc.queryForObject("""
				SELECT pg_get_constraintdef(oid) FROM pg_constraint
				WHERE conrelid = 'solicitudes_reposicion'::regclass AND conname = 'ck_reposicion_datos'
				""", String.class);
		jdbc.execute("ALTER TABLE solicitudes_reposicion DROP CONSTRAINT ck_reposicion_datos");
		insertar.run();
		jdbc.execute("ALTER TABLE solicitudes_reposicion ADD CONSTRAINT ck_reposicion_datos " + control);
	}

	@Test
	void trazabilidadLoteRecorreAmbosSentidosYDescuentaDevoluciones() throws Exception {
		var caso = prepararCalidadLote("traza-consumo", false, 20);
		UUID producto = productoTrazado(caso.operacion());
		String salida = altaComo("movimientos-inventario", salidaCalidad(caso, 8), caso.inventario()).path("id").asText();
		altaComo("movimientos-inventario", datosMovimiento("SALIDA", caso.articulo(), caso.almacen(),
				caso.lote(), 1, UUID.randomUUID()), caso.inventario());
		devolverTrazado(caso, salida, 3);
		var origen = trazaLote(producto, caso.calidad());
		assertThat(origen.path("origen").path("ordenId").asText()).isEqualTo(caso.orden().toString());
		assertThat(origen.path("materiales").size()).isEqualTo(1);
		var material = origen.path("materiales").get(0);
		assertThat(material.path("loteId").asText()).isEqualTo(caso.lote().toString());
		assertThat(material.path("cantidadNeta").asInt()).isEqualTo(5);
		assertThat(material.path("movimientoId").asText()).isEqualTo(salida);
		var destino = trazaLote(caso.lote(), caso.calidad());
		assertThat(destino.path("usos").get(0)).isEqualTo(material);
		assertThat(destino.path("productosAfectados").size()).isEqualTo(1);
		assertThat(destino.path("productosAfectados").get(0).path("loteId").asText()).isEqualTo(producto.toString());
		devolverTrazado(caso, salida, 5);
		assertThat(trazaLote(producto, caso.calidad()).path("materiales").size()).isZero();
		assertThat(trazaLote(caso.lote(), caso.calidad()).path("productosAfectados").size()).isZero();
	}

	@Test
	void trazabilidadLoteDistingueInspeccionesDeOrdenYDeOtrosLotes() throws Exception {
		var caso = prepararCalidadLote("traza-inspeccion", true, 0);
		UUID linea = UUID.randomUUID(), maquina = UUID.randomUUID();
		jdbc.update("INSERT INTO lineas (id, nombre, area_id) SELECT ?, 'Línea A', area_id FROM ordenes_produccion WHERE id = ?",
				linea, caso.orden());
		jdbc.update("UPDATE ordenes_produccion SET linea_id = ? WHERE id = ?", linea, caso.orden());
		jdbc.update("INSERT INTO maquinas (id, linea_id) VALUES (?, ?)", maquina, linea);
		jdbc.update("INSERT INTO envios_ordenes (id, orden_id, maquina_id) VALUES (?, ?, ?)", UUID.randomUUID(), caso.orden(), maquina);
		jdbc.update("INSERT INTO inspecciones (id, orden_id, estado) VALUES (?, ?, 'APROBADA')", UUID.randomUUID(), caso.orden());
		jdbc.update("INSERT INTO inspecciones (id, lote_id, estado) VALUES (?, ?, 'PENDIENTE'), (?, ?, 'AJENA')",
				UUID.randomUUID(), caso.lote(), UUID.randomUUID(), productoTrazado(caso.operacion()));
		jdbc.update("INSERT INTO bloqueos_lote (id, lote_id, cantidad, motivo) VALUES (?, ?, 1, 'Revisión')",
				UUID.randomUUID(), caso.lote());
		var traza = trazaLote(caso.lote(), caso.calidad());
		assertThat(traza.path("origen").path("lineaId").asText()).isEqualTo(linea.toString());
		assertThat(traza.path("maquinas").get(0).path("id").asText()).isEqualTo(maquina.toString());
		assertThat(traza.path("maquinas").get(0).path("vinculo").asText()).isEqualTo("ENVIO_ORDEN");
		var calidad = traza.path("calidad");
		assertThat(calidad.path("inspecciones").size()).isEqualTo(2);
		assertThat(calidad.path("inspecciones").toString()).contains("ORDEN", "LOTE").doesNotContain("AJENA");
		assertThat(calidad.path("incidencias").get(0).path("tipo").asText()).isEqualTo("BLOQUEO");
	}

	@Test
	void trazabilidadLoteRestringeRolAreaYRelacionesHistoricasCruzadas() throws Exception {
		var caso = prepararCalidadLote("traza-ambito", false, 10);
		var otro = prepararCalidadLote("traza-externa", true, 0);
		String ruta = "/api/v1/lotes/" + caso.lote() + "/trazabilidad";
		mvc.perform(get(ruta).with(caso.inventario())).andExpect(status().isForbidden());
		mvc.perform(get(ruta).with(caso.externo())).andExpect(status().isNotFound());
		jdbc.update("""
				INSERT INTO movimientos_inventario (id, tipo, lote_id, articulo_id, almacen_id, cantidad, operacion_orden_id)
				VALUES (?, 'SALIDA', ?, ?, ?, 1, ?)
				""", UUID.randomUUID(), caso.lote(), caso.articulo(), caso.almacen(), otro.operacion());
		var material = trazaLote(caso.lote(), caso.calidad());
		assertThat(material.path("usos").size()).isZero();
		assertThat(material.path("productosAfectados").size()).isZero();
		assertThat(material.path("faltantes").toString()).contains("Usos fuera de tu ámbito (1).",
				"Lotes producidos fuera de tu ámbito (1).").doesNotContain("Sin operación de origen", "sin lote producido vinculado");
		assertThat(material.toString()).doesNotContain(otro.lote().toString(), otro.operacion().toString());
		var producto = trazaLote(otro.lote(), otro.calidad());
		assertThat(producto.path("materiales").size()).isZero();
		assertThat(producto.path("faltantes").toString()).contains("Consumos de materiales fuera de tu ámbito (1).")
				.doesNotContain("Sin consumos netos");
		assertThat(producto.toString()).doesNotContain(caso.lote().toString(), caso.articulo().toString());
	}

	private UUID productoTrazado(UUID operacion) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO lotes (id, codigo, operacion_origen_id) VALUES (?, ?, ?)", id, "PT-" + id, operacion);
		return id;
	}

	private void devolverTrazado(LoteCalidadPrueba caso, String salida, int cantidad) throws Exception {
		altaComo("movimientos-inventario", agregarCampo(datosMovimiento("DEVOLUCION", caso.articulo(), caso.almacen(),
				caso.lote(), cantidad, UUID.randomUUID()), "movimientoOrigenId", salida), caso.inventario());
	}

	private JsonNode trazaLote(UUID lote, RequestPostProcessor actor) throws Exception {
		return deserializar(mvc.perform(get("/api/v1/lotes/{id}/trazabilidad", lote).with(actor)).andExpect(status().isOk()));
	}

	@Test
	void trazabilidadLoteUsaPasosDePorcionSinDuplicarNiInferirPorOrden() throws Exception {
		var caso = prepararCalidadLote("traza-porcion", false, 20);
		UUID origen = UUID.randomUUID(), registro = UUID.randomUUID(), porcion = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO operaciones_orden (id, orden_id, operacion_producto_id)
				SELECT ?, orden_id, operacion_producto_id FROM operaciones_orden WHERE id = ?
				""", origen, caso.operacion());
		UUID producto = productoTrazado(origen);
		productoTrazado(origen);
		altaComo("movimientos-inventario", salidaCalidad(caso, 6), caso.inventario());
		var inicial = trazaLote(caso.lote(), caso.calidad());
		assertThat(inicial.path("productosAfectados").size()).isZero();
		assertThat(inicial.path("faltantes").toString()).contains("sin lote producido");
		jdbc.update("INSERT INTO registros_produccion (id, operacion_orden_id, total) VALUES (?, ?, 10)", registro, origen);
		jdbc.update("""
				INSERT INTO porciones_lote (id, lote_id, origen_id, orden_id, registro_produccion_id,
				                            origen_catalogo_id, cantidad, unidad, estado)
				SELECT ?, ?, id, orden_id, ?, operacion_producto_id, 10, 'ud', 'ACTIVA'
				FROM operaciones_orden WHERE id = ?
				""", porcion, producto, registro, origen);
		for (String tipo : List.of("PROCESO", "REPROCESO")) {
			jdbc.update("""
					INSERT INTO pasos_porcion_lote (id, porcion_id, orden_id, operacion_id, operacion_catalogo_id,
					                                clave_operacion, tipo, responsable_id)
					SELECT ?, ?, orden_id, id, operacion_producto_id, ?, ?, ? FROM operaciones_orden WHERE id = ?
					""", UUID.randomUUID(), porcion, UUID.randomUUID(), tipo, UUID.fromString(caso.calidadId()), caso.operacion());
		}
		var afectados = trazaLote(caso.lote(), caso.calidad()).path("productosAfectados");
		assertThat(afectados.size()).isEqualTo(1);
		assertThat(afectados.get(0).path("loteId").asText()).isEqualTo(producto.toString());
		var materiales = trazaLote(producto, caso.calidad()).path("materiales");
		assertThat(materiales.size()).isEqualTo(1);
		assertThat(materiales.get(0).path("cantidadNeta").asInt()).isEqualTo(6);
	}

	@Test
	void trazabilidadLoteRespetaDestinatariosDeAlertasYPermisosDeParadas() throws Exception {
		var caso = prepararCalidadLote("traza-incidencias", true, 0);
		jdbc.update("""
				INSERT INTO alertas (id, area_id, origen, lote_id, estado, creada_en)
				SELECT ?, area_id, 'PARADA_MAQUINA', ?, 'ABIERTA', now() FROM ordenes_produccion WHERE id = ?
				""", UUID.randomUUID(), caso.lote(), caso.orden());
		jdbc.update("INSERT INTO paradas (id, orden_id, inicio, descripcion) VALUES (?, ?, now(), 'Atasco')",
				UUID.randomUUID(), caso.orden());
		var sinPermiso = trazaLote(caso.lote(), caso.calidad()).path("calidad");
		assertThat(sinPermiso.path("incidencias").size()).isZero();
		asignarRol(caso.calidadId(), "SUPERVISION_PRODUCCION");
		var conPermiso = trazaLote(caso.lote(), caso.calidad()).path("calidad").path("incidencias");
		assertThat(conPermiso.size()).isEqualTo(2);
		assertThat(conPermiso.toString()).contains("ALERTA", "Atasco");
	}

	@Test
	void trazabilidadLoteCuentaSinAreaSinExponerDatosNiContarDevolucionesTotales() throws Exception {
		var caso = prepararCalidadLote("traza-sin-area", false, 10);
		var producto = productoTrazado(caso.operacion());
		String primero = altaComo("movimientos-inventario", salidaCalidad(caso, 2), caso.inventario()).path("id").asText();
		devolverTrazado(caso, primero, 2);
		altaComo("movimientos-inventario", salidaCalidad(caso, 3), caso.inventario());
		jdbc.update("UPDATE lotes SET area_id = NULL WHERE id = ?", caso.lote());
		var traza = trazaLote(producto, caso.calidad());
		assertThat(traza.path("materiales").size()).isZero();
		assertThat(traza.path("faltantes").toString()).contains("Consumos de materiales sin área identificada (1).")
				.doesNotContain("Sin consumos netos");
		assertThat(traza.toString()).doesNotContain(caso.lote().toString(), "traza-sin-area");
	}

	@Test
	void trazabilidadLoteConservaInspeccionYAlertaDeLaOrdenConsumidora() throws Exception {
		var caso = prepararCalidadLote("traza-consumidora", false, 10);
		asignarRol(caso.calidadId(), "SUPERVISION_PRODUCCION");
		jdbc.update("INSERT INTO inspecciones (id, lote_id, orden_id) VALUES (?, ?, ?)",
				UUID.randomUUID(), caso.lote(), caso.orden());
		jdbc.update("""
				INSERT INTO alertas (id, area_id, origen, lote_id, orden_id, estado)
				SELECT ?, area_id, 'PARADA_MAQUINA', ?, id, 'ABIERTA' FROM ordenes_produccion WHERE id = ?
				""", UUID.randomUUID(), caso.lote(), caso.orden());
		var calidad = trazaLote(caso.lote(), caso.calidad()).path("calidad");
		assertThat(calidad.path("inspecciones").get(0).path("alcance").asText()).isEqualTo("LOTE");
		assertThat(calidad.path("incidencias").get(0).path("tipo").asText()).isEqualTo("ALERTA");
	}

	@Test
	void trazabilidadLoteDiferenciaBloqueosParcialesYLevantados() throws Exception {
		var caso = prepararCalidadLote("traza-vigencia", false, 0);
		var bloqueo = UUID.randomUUID();
		jdbc.update("INSERT INTO bloqueos_lote (id, lote_id, cantidad) VALUES (?, ?, 5)", bloqueo, caso.lote());
		for (int cantidad : List.of(2, 3)) {
			jdbc.update("INSERT INTO disposiciones_lote (id, bloqueo_id, cantidad, decision) VALUES (?, ?, ?, 'LIBERACION')",
					UUID.randomUUID(), bloqueo, cantidad);
			var incidencia = trazaLote(caso.lote(), caso.calidad()).path("calidad").path("incidencias").get(0);
			assertThat(incidencia.path("cantidadVigente").asInt()).isEqualTo(cantidad == 2 ? 3 : 0);
			assertThat(incidencia.path("estadoBloqueo").asText()).isEqualTo(cantidad == 2 ? "VIGENTE" : "LEVANTADO");
		}
	}

	@Test
	void trazabilidadLoteConservaEnvioSinLineaActualYFueraDelArea() throws Exception {
		var caso = prepararCalidadLote("traza-traslado", true, 0);
		UUID maquina = UUID.randomUUID(), linea = UUID.randomUUID();
		jdbc.update("INSERT INTO maquinas (id, nombre) VALUES (?, 'Nombre privado')", maquina);
		jdbc.update("INSERT INTO envios_ordenes (id, orden_id, maquina_id) VALUES (?, ?, ?)", UUID.randomUUID(), caso.orden(), maquina);
		assertThat(trazaLote(caso.lote(), caso.calidad()).path("maquinas").get(0).path("id").asText()).isEqualTo(maquina.toString());
		jdbc.update("INSERT INTO lineas (id, area_id) VALUES (?, ?)", linea, UUID.fromString(altaArea("Traslado de máquina")));
		jdbc.update("UPDATE maquinas SET linea_id = ? WHERE id = ?", linea, maquina);
		var traza = trazaLote(caso.lote(), caso.calidad());
		assertThat(traza.path("maquinas").get(0).path("vinculo").asText()).isEqualTo("ENVIO_ORDEN");
		assertThat(traza.toString()).doesNotContain("Nombre privado", "Sin máquina identificada");
	}

	@Test
	void trazabilidadLotePaginaCodigosRepetidosSoloEnAreasVisibles() throws Exception {
		var caso = prepararCalidadLote("traza-selector", false, 0);
		for (String codigo : List.of("traza-selector", "  traza-selector ", "\ttraza-selector\u00A0")) {
			jdbc.update("INSERT INTO lotes (id, codigo, area_id) SELECT ?, ?, area_id FROM lotes WHERE id = ?",
					UUID.randomUUID(), codigo, caso.lote());
		}
		String ruta = "/api/v1/lotes/selector?size=1&texto=TRAZA-selector";
		for (int pagina = 0; pagina < 4; pagina++) {
			mvc.perform(get(ruta + "&page=" + pagina).with(caso.calidad())).andExpect(status().isOk())
					.andExpect(jsonPath("$.page.totalElements").value(4))
					.andExpect(jsonPath("$.content[0].duplicado").value(true));
		}
		mvc.perform(get(ruta).with(caso.externo())).andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(0));
	}

	@Test
	void trazabilidadLoteSinOrdenDeOrigenNoRevelaUnLoteSinAmbito() throws Exception {
		var caso = prepararCalidadLote("traza-huerfana", false, 0);
		UUID operacion = UUID.randomUUID();
		jdbc.update("INSERT INTO operaciones_orden (id) VALUES (?)", operacion);
		mvc.perform(get("/api/v1/lotes/{id}/trazabilidad", productoTrazado(operacion)).with(caso.calidad()))
				.andExpect(status().isNotFound());
	}

	@Test
	void trazabilidadLotePriorizaLineaDelRegistroRaizTrasReprogramarOrden() throws Exception {
		var caso = prepararCalidadLote("traza-fabricacion", true, 0);
		UUID inicial = UUID.randomUUID(), posterior = UUID.randomUUID(), registro = UUID.randomUUID();
		for (UUID linea : List.of(inicial, posterior)) {
			jdbc.update("INSERT INTO lineas (id, nombre, area_id) SELECT ?, ?, area_id FROM ordenes_produccion WHERE id = ?",
					linea, linea.equals(inicial) ? "Fabricación" : "Programación posterior", caso.orden());
		}
		jdbc.update("UPDATE ordenes_produccion SET linea_id = ? WHERE id = ?", inicial, caso.orden());
		jdbc.update("INSERT INTO registros_produccion (id, operacion_orden_id, linea_id, total) VALUES (?, ?, ?, 10)",
				registro, caso.operacion(), inicial);
		jdbc.update("""
				INSERT INTO porciones_lote (id, lote_id, origen_id, orden_id, registro_produccion_id,
				                            origen_catalogo_id, cantidad, unidad, estado)
				SELECT ?, ?, id, orden_id, ?, operacion_producto_id, 10, 'ud', 'ACTIVA'
				FROM operaciones_orden WHERE id = ?
				""", UUID.randomUUID(), caso.lote(), registro, caso.operacion());
		jdbc.update("UPDATE ordenes_produccion SET linea_id = ? WHERE id = ?", posterior, caso.orden());

		var origen = trazaLote(caso.lote(), caso.calidad()).path("origen");
		assertThat(origen.path("lineaId").asText()).isEqualTo(inicial.toString());
		assertThat(origen.path("linea").asText()).isEqualTo("Fabricación");
		assertThat(origen.path("fuenteLinea").asText()).isEqualTo("REGISTRO_PRODUCCION");

		// Un segundo lote de la misma operación no hereda la porción del primero.
		var segundo = trazaLote(productoTrazado(caso.operacion()), caso.calidad());
		assertThat(segundo.path("origen").path("lineaId").asText()).isEqualTo(posterior.toString());
		assertThat(segundo.path("origen").path("fuenteLinea").asText()).isEqualTo("ASIGNACION_ACTUAL");
		assertThat(segundo.path("faltantes").toString()).contains("Sin línea de fabricación acreditada");

		jdbc.update("UPDATE registros_produccion SET linea_id = NULL WHERE id = ?", registro);
		var incompleto = trazaLote(caso.lote(), caso.calidad()).path("origen");
		assertThat(incompleto.path("fuenteLinea").asText()).isEqualTo("ASIGNACION_ACTUAL");
		assertThat(incompleto.path("linea").asText()).isEqualTo("Programación posterior");
		jdbc.update("UPDATE ordenes_produccion SET linea_id = NULL WHERE id = ?", caso.orden());
		var sinLinea = trazaLote(caso.lote(), caso.calidad()).path("origen");
		assertThat(sinLinea.path("lineaId").isNull()).isTrue();
		assertThat(sinLinea.path("fuenteLinea").isNull()).isTrue();
	}

	@Test
	void reservasHu13AgrupanRequerimientosYRespetanArea() throws Exception {
		var caso = prepararCalidadLote("hu13-consulta", false, 6);
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo=5 WHERE id=?", caso.orden());
		jdbc.update("""
				INSERT INTO materiales_requeridos (id, operacion_id, articulo_id, cantidad_por_unidad)
				SELECT ?, operacion_producto_id, ?, 2 FROM operaciones_orden WHERE id=?
				""", UUID.randomUUID(), caso.articulo(), caso.operacion());
		String ruta = "/api/v1/ordenes-produccion/{id}/materiales";
		mvc.perform(get(ruta, caso.orden()).with(caso.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].requerida").value(15))
				.andExpect(jsonPath("$[0].disponible").value(6)).andExpect(jsonPath("$[0].faltante").value(9))
				.andExpect(jsonPath("$[0].opciones[0].loteId").value(caso.lote().toString()));
		var ajeno = usuarioDeArea("hu13-ajeno", altaArea("Otra HU13"), "SUPERVISION_PRODUCCION");
		mvc.perform(get(ruta, caso.orden()).with(ajeno)).andExpect(status().isNotFound());
	}

	@Test
	void reservasHu13ParcialesYCompletasRespetanLaMeta() throws Exception {
		var caso = prepararCalidadLote("hu13-parcial", true, 120);
		String area = jdbc.queryForObject("SELECT area_id::text FROM ordenes_produccion WHERE id=?", String.class, caso.orden());
		var supervisor = usuarioDeArea("hu13-supervisor", area, "SUPERVISION_PRODUCCION");
		altaComo("reservas-materiales", datosReservaCalidad(caso, 40), supervisor);
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/materiales", caso.orden()).with(supervisor))
				.andExpect(status().isOk()).andExpect(jsonPath("$[0].reservada").value(40))
				.andExpect(jsonPath("$[0].pendiente").value(60)).andExpect(jsonPath("$[0].disponible").value(80));
		enviarAlta("reservas-materiales", datosReservaCalidad(caso, 61), supervisor).andExpect(status().isConflict());
		altaComo("reservas-materiales", datosReservaCalidad(caso, 60), supervisor);
		enviarAlta("reservas-materiales", datosReservaCalidad(caso, 1), supervisor).andExpect(status().isConflict());
	}

	@Test
	void reservasHu13OrdenesConcurrentesCompitenPorElMismoSaldo() throws Exception {
		var caso = prepararCalidadLote("hu13-concurrente", false, 10);
		UUID otra = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO ordenes_produccion (id, area_id, estado, cantidad_objetivo)
				SELECT ?, area_id, estado, cantidad_objetivo FROM ordenes_produccion WHERE id=?
				""", otra, caso.orden());
		jdbc.update("""
				INSERT INTO operaciones_orden (id, orden_id, operacion_producto_id)
				SELECT ?, ?, operacion_producto_id FROM operaciones_orden WHERE id=?
				""", UUID.randomUUID(), otra, caso.operacion());
		var inicio = new CyclicBarrier(2);
		try (var ejecutor = Executors.newFixedThreadPool(2)) {
			var resultados = java.util.List.of(caso.orden(), otra).stream().map(orden -> ejecutor.submit(() -> {
				inicio.await(10, TimeUnit.SECONDS);
				var datos = datosReservaCalidad(caso, 7).replace(caso.orden().toString(), orden.toString());
				return enviarAlta("reservas-materiales", datos, caso.inventario()).andReturn().getResponse().getStatus();
			})).toList();
			assertThat(java.util.List.of(resultados.get(0).get(30, TimeUnit.SECONDS), resultados.get(1).get(30, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(201, 409);
		}
		for (UUID orden : java.util.List.of(caso.orden(), otra)) {
			mvc.perform(get("/api/v1/ordenes-produccion/{id}/materiales", orden).with(caso.inventario()))
					.andExpect(status().isOk()).andExpect(jsonPath("$[0].disponible").value(3));
		}
	}

	@Test
	void reservasHu13LiberarExigeMotivoYRespetaCalidad() throws Exception {
		var caso = prepararCalidadLote("hu13-liberar", false, 10);
		var id = altaComo("reservas-materiales", datosReservaCalidad(caso, 6), caso.inventario()).path("id").asText();
		altaComo("bloqueos-lote", agregarCampo(datosBloqueoCalidad(caso, 4, UUID.randomUUID(), "\"RESERVA\""),
				"reservaId", id), caso.calidad());
		String ruta = "reservas-materiales/" + id + "/liberacion";
		enviarAlta(ruta, "{\"motivo\":\"  \u200B\"}", caso.inventario()).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/reservas-materiales").param("ordenId", caso.orden().toString()).with(caso.inventario()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].estado").value("ACTIVA"));
		String motivo = "{\"motivo\":\"Cambio de plan\"}";
		enviarAlta(ruta, motivo, caso.inventario()).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("LIBERADA"));
		enviarAlta(ruta, motivo, caso.inventario()).andExpect(status().isConflict());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/materiales", caso.orden()).with(caso.inventario()))
				.andExpect(status().isOk()).andExpect(jsonPath("$[0].reservada").value(0))
				.andExpect(jsonPath("$[0].disponible").value(6));
	}

	@Test
	void reservasHu13HistorialIdentificaResponsablesYLimitaPorArea() throws Exception {
		var caso = prepararCalidadLote("hu13-historial", false, 10);
		var id = altaComo("reservas-materiales", datosReservaCalidad(caso, 3), caso.inventario()).path("id").asText();
		String area = jdbc.queryForObject("SELECT area_id::text FROM ordenes_produccion WHERE id=?", String.class, caso.orden());
		var supervisor = usuarioDeArea("hu13-historial-supervisor", area, "SUPERVISION_PRODUCCION");
		var externo = usuarioDeArea("hu13-historial-ajeno", altaArea("HU13 ajena"), "SUPERVISION_PRODUCCION");
		String ruta = "reservas-materiales/" + id + "/liberacion";
		String motivo = "{\"motivo\":\"  Reprogramación  \"}";
		enviarAlta(ruta, motivo, externo).andExpect(status().isNotFound());
		enviarAlta(ruta, motivo, supervisor).andExpect(status().isOk());
		enviarAlta(ruta, motivo, supervisor).andExpect(status().isConflict());
		String eventos = "/api/v1/eventos-reserva";
		mvc.perform(get(eventos).param("reservaId", id).with(externo)).andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(0));
		var historial = deserializar(mvc.perform(get(eventos).param("reservaId", id).param("sort", "ocurridoEn,asc")
				.with(supervisor)).andExpect(status().isOk())).path("content");
		assertThat(historial.size()).isEqualTo(2);
		assertThat(historial.get(0).path("accion").asText()).isEqualTo("RESERVA");
		assertThat(historial.get(1).path("accion").asText()).isEqualTo("LIBERACION");
		assertThat(historial.get(1).path("motivo").asText()).isEqualTo("Reprogramación");
		assertThat(historial.get(0).path("responsableId").asText()).isNotEqualTo(historial.get(1).path("responsableId").asText());
		for (var evento : historial) {
			assertThat(evento.path("ordenId").asText()).isEqualTo(caso.orden().toString());
			assertThat(evento.path("articuloId").asText()).isEqualTo(caso.articulo().toString());
			assertThat(evento.path("cantidad").asInt()).isEqualTo(3);
			assertThat(evento.path("ocurridoEn").asText()).isNotBlank();
		}
	}

	@Test
	void reservasHu13VersionConMaterialSinLoteYReservaHistoricaNoFinita() throws Exception {
		var caso = prepararCalidadLote("hu13-version", false, 0);
		UUID version = UUID.randomUUID(), operacion = UUID.randomUUID(), articulo = UUID.randomUUID();
		jdbc.update("INSERT INTO versiones_producto (id) VALUES (?)", version);
		jdbc.update("UPDATE ordenes_produccion SET version_id=?, cantidad_objetivo=8 WHERE id=?", version, caso.orden());
		jdbc.update("INSERT INTO operaciones_producto (id, version_id, nombre) VALUES (?, ?, 'Preparación')", operacion, version);
		jdbc.update("INSERT INTO articulos (id, unidad, requiere_lote, activo) VALUES (?, 'kg', false, true)", articulo);
		jdbc.update("INSERT INTO materiales_requeridos (id, operacion_id, articulo_id, cantidad_por_unidad) VALUES (?, ?, ?, 0.5)",
				UUID.randomUUID(), operacion, articulo);
		altaComo("movimientos-inventario", """
				{"tipo":"ENTRADA","articuloId":"%s","almacenId":"%s","cantidad":5,"claveOperacion":"%s"}
				""".formatted(articulo, caso.almacen(), UUID.randomUUID()), caso.inventario());
		String ruta = "/api/v1/ordenes-produccion/{id}/materiales";
		mvc.perform(get(ruta, caso.orden()).with(caso.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].requerida").value(4))
				.andExpect(jsonPath("$[0].disponible").value(5));
		altaComo("reservas-materiales", """
				{"ordenId":"%s","articuloId":"%s","almacenId":"%s","cantidad":"1.5"}
				""".formatted(caso.orden(), articulo, caso.almacen()), caso.inventario());
		UUID anterior = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO reservas_materiales (id, orden_id, articulo_id, almacen_id, cantidad, estado)
				VALUES (?, ?, ?, ?, 'NaN', 'ACTIVA')
				""", anterior, caso.orden(), articulo, caso.almacen());
		mvc.perform(get("/api/v1/reservas-materiales").param("ordenId", caso.orden().toString()).with(caso.inventario()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(2));
		mvc.perform(get("/api/v1/reservas-materiales/{id}", anterior).with(caso.inventario()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.cantidadNoFinita").value("NaN"));
		mvc.perform(get(ruta, caso.orden()).with(caso.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].pendiente").doesNotExist()).andExpect(jsonPath("$[0].disponible").doesNotExist());
		enviarAlta("reservas-materiales/" + anterior + "/liberacion", "{\"motivo\":\"Prueba\"}", caso.inventario())
				.andExpect(status().isConflict());
	}

	@Test
	void reservasHu13HistorialYSaldoSeConfirmanJuntos() throws Exception {
		var caso = prepararCalidadLote("hu13-atomicidad", false, 10);
		var id = altaComo("reservas-materiales", datosReservaCalidad(caso, 3), caso.inventario()).path("id").asText();
		jdbc.execute("ALTER TABLE eventos_reserva ADD CONSTRAINT prueba_hu13_historial CHECK (reserva_id <> '"
				+ UUID.fromString(id) + "' OR accion <> 'LIBERACION')");
		try {
			enviarAlta("reservas-materiales/" + id + "/liberacion", "{\"motivo\":\"Reprogramación\"}", caso.inventario())
					.andExpect(status().is4xxClientError());
		} finally {
			jdbc.execute("ALTER TABLE eventos_reserva DROP CONSTRAINT prueba_hu13_historial");
		}
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/materiales", caso.orden()).with(caso.inventario()))
				.andExpect(status().isOk()).andExpect(jsonPath("$[0].reservada").value(3))
				.andExpect(jsonPath("$[0].disponible").value(7));
	}

	@Test
	void reservasHu13ExcluyenVencidosInclusoSinLoteAsignado() throws Exception {
		var c = prepararCalidadLote("hu13-vencido", false, 10);
		jdbc.update("UPDATE lotes SET vencimiento=current_date-2 WHERE id=?", c.lote());
		String ruta = "/api/v1/ordenes-produccion/{id}/materiales";
		mvc.perform(get(ruta, c.orden()).with(c.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].disponible").value(0)).andExpect(jsonPath("$[0].opciones.length()").value(0));
		enviarAlta("reservas-materiales", datosReservaCalidad(c, 1), c.inventario()).andExpect(status().isConflict());
		String libre = datosReservaCalidad(c, 1).replace("\"loteId\":\"" + c.lote() + "\",", "");
		enviarAlta("reservas-materiales", libre, c.inventario()).andExpect(status().isConflict());

		UUID vigente = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO lotes (id, articulo_id, area_id, vencimiento)
				SELECT ?, articulo_id, area_id, current_date+2 FROM lotes WHERE id=?
				""", vigente, c.lote());
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", c.articulo(), c.almacen(), vigente, 3,
				UUID.randomUUID()), c.inventario());
		jdbc.update("UPDATE ordenes_produccion SET fin_programado=(current_date+4)::timestamp AT TIME ZONE 'America/La_Paz' WHERE id=?", c.orden());
		enviarAlta("reservas-materiales", datosReservaCalidad(c, 1).replace(c.lote().toString(), vigente.toString()),
				c.inventario()).andExpect(status().isConflict());
		jdbc.update("UPDATE ordenes_produccion SET fin_programado=(current_date+3)::timestamp AT TIME ZONE 'America/La_Paz' WHERE id=?", c.orden());
		altaComo("reservas-materiales", libre, c.inventario());
		mvc.perform(get(ruta, c.orden()).with(c.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].disponible").value(2)).andExpect(jsonPath("$[0].opciones[0].disponible").value(2));
		enviarAlta("reservas-materiales", datosReservaCalidad(c, 3).replace(c.lote().toString(), vigente.toString()),
				c.inventario()).andExpect(status().isConflict());
	}

	@Test
	void reservasHu13SaldoAjenoInvalidoNoConfirmaFaltante() throws Exception {
		var c = prepararCalidadLote("hu13-saldo-incierto", false, 10);
		jdbc.update("""
				INSERT INTO reservas_materiales (id, articulo_id, almacen_id, lote_id, cantidad, estado)
				VALUES (?, ?, ?, ?, -1, 'ACTIVA')
				""", UUID.randomUUID(), c.articulo(), c.almacen(), c.lote());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/materiales", c.orden()).with(c.inventario()))
				.andExpect(status().isOk()).andExpect(jsonPath("$[0].pendiente").value(100))
				.andExpect(jsonPath("$[0].disponible").doesNotExist()).andExpect(jsonPath("$[0].faltante").doesNotExist())
				.andExpect(jsonPath("$[0].opciones.length()").value(0));
		enviarAlta("reservas-materiales", datosReservaCalidad(c, 1), c.inventario()).andExpect(status().isConflict());
		UUID otro = UUID.randomUUID();
		jdbc.update("INSERT INTO almacenes (id, activo) VALUES (?, true)", otro);
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", c.articulo(), otro, c.lote(), 5, UUID.randomUUID()),
				c.inventario());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/materiales", c.orden()).with(c.inventario()))
				.andExpect(status().isOk()).andExpect(jsonPath("$[0].disponible").doesNotExist())
				.andExpect(jsonPath("$[0].faltante").doesNotExist()).andExpect(jsonPath("$[0].opciones.length()").value(1))
				.andExpect(jsonPath("$[0].opciones[0].almacenId").value(otro.toString()))
				.andExpect(jsonPath("$[0].opciones[0].disponible").value(5));
		altaComo("reservas-materiales", datosReservaCalidad(c, 5).replace(c.almacen().toString(), otro.toString()), c.inventario());
	}

	private int bloquearFilaHu13(java.sql.Connection conexion, String sql, UUID id) throws Exception {
		conexion.setAutoCommit(false);
		try (var sentencia = conexion.prepareStatement(sql)) {
			sentencia.setObject(1, id);
			try (var filas = sentencia.executeQuery()) {
				assertThat(filas.next()).isTrue();
				return filas.getInt(1);
			}
		}
	}

	@Test
	void reservasHu13ReposicionYReservaEsperanEnElMismoOrden() throws Exception {
		var c = prepararCalidadLote("hu13-espera", false, 10);
		try (var ejecutor = Executors.newFixedThreadPool(2); var conexion = jdbc.getDataSource().getConnection()) {
			int pid = bloquearFilaHu13(conexion, "SELECT pg_backend_pid() FROM articulos WHERE id=? FOR UPDATE", c.articulo());
			try {
				var solicitud = ejecutor.submit(() -> enviarAlta("solicitudes-reposicion", """
						{"ordenId":"%s","articuloId":"%s","cantidad":2,"motivo":"Bajo mínimo"}
						""".formatted(c.orden(), c.articulo()), c.inventario()).andReturn().getResponse().getStatus());
				int solicitante = esperarBloqueoPostgresql(pid, "articulos");
				var reserva = ejecutor.submit(() -> enviarAlta("reservas-materiales", datosReservaCalidad(c, 2),
						c.inventario()).andReturn().getResponse().getStatus());
				esperarBloqueoPostgresql(solicitante, "ordenes_produccion");
				conexion.rollback();
				assertThat(solicitud.get(10, TimeUnit.SECONDS)).isEqualTo(201);
				assertThat(reserva.get(10, TimeUnit.SECONDS)).isEqualTo(201);
			} finally {
				conexion.rollback();
			}
		}
	}

	@Test
	void reservasHu13RevocacionDuranteLaEsperaImpideAltaYLiberacion() throws Exception {
		var c = prepararCalidadLote("hu13-revocar", false, 10);
		String area = jdbc.queryForObject("SELECT area_id::text FROM ordenes_produccion WHERE id=?", String.class, c.orden());
		var id = altaComo("reservas-materiales", datosReservaCalidad(c, 2), c.inventario()).path("id").asText();
		for (String rol : java.util.List.of("INVENTARIO", "SUPERVISION_PRODUCCION")) {
			String identidad = "hu13-revoca-" + rol;
			String cuenta = altaUsuario(identidad, area, true);
			asignarRol(cuenta, rol);
			try (var ejecutor = Executors.newSingleThreadExecutor(); var conexion = jdbc.getDataSource().getConnection()) {
				int pid = bloquearFilaHu13(conexion, "SELECT pg_backend_pid() FROM usuarios WHERE id=? FOR UPDATE", UUID.fromString(cuenta));
				try {
					var resultado = ejecutor.submit(() -> ("INVENTARIO".equals(rol)
							? enviarAlta("reservas-materiales", datosReservaCalidad(c, 1), user(identidad))
							: enviarAlta("reservas-materiales/" + id + "/liberacion", "{\"motivo\":\"Cambio\"}", user(identidad)))
							.andReturn().getResponse().getStatus());
					esperarBloqueoPostgresql(pid, "usuarios");
					try (var retirar = conexion.prepareStatement("UPDATE usuario_roles SET retirado_en=clock_timestamp(), retirado_por=? WHERE usuario_id=?")) {
						retirar.setObject(1, UUID.fromString(c.calidadId()));
						retirar.setObject(2, UUID.fromString(cuenta));
						assertThat(retirar.executeUpdate()).isEqualTo(1);
					}
					conexion.commit();
					assertThat(resultado.get(10, TimeUnit.SECONDS)).isEqualTo(403);
				} finally {
					conexion.rollback();
				}
			}
		}
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/materiales", c.orden()).with(c.inventario()))
				.andExpect(status().isOk()).andExpect(jsonPath("$[0].reservada").value(2));
	}

	@Test
	void reservasHu13ReprogramarExigeLiberarYReemplazarSoloLaCoberturaVencida() throws Exception {
		var c = prepararCalidadLote("hu13-reprogramada", false, 10);
		jdbc.update("UPDATE lotes SET vencimiento=current_date+2 WHERE id=?", c.lote());
		UUID reemplazo = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO lotes (id, articulo_id, area_id)
				SELECT ?, articulo_id, area_id FROM lotes WHERE id=?
				""", reemplazo, c.lote());
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", c.articulo(), c.almacen(), reemplazo, 10,
				UUID.randomUUID()), c.inventario());
		jdbc.update("""
				UPDATE ordenes_produccion SET cantidad_objetivo=10,
				fin_programado=(current_date+3)::timestamp AT TIME ZONE 'America/La_Paz' WHERE id=?
				""", c.orden());
		var original = altaComo("reservas-materiales", datosReservaCalidad(c, 10), c.inventario()).path("id").asText();
		String ruta = "/api/v1/ordenes-produccion/{id}/materiales";
		mvc.perform(get(ruta, c.orden()).with(c.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].pendiente").value(0)).andExpect(jsonPath("$[0].coberturaUtilizable").value(10));

		jdbc.update("UPDATE ordenes_produccion SET fin_programado=fin_programado+interval '1 second' WHERE id=?", c.orden());
		mvc.perform(get(ruta, c.orden()).with(c.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].reservada").value(10)).andExpect(jsonPath("$[0].coberturaUtilizable").value(0))
				.andExpect(jsonPath("$[0].pendiente").value(10)).andExpect(jsonPath("$[0].porLiberar").value(10))
				.andExpect(jsonPath("$[0].disponible").value(10)).andExpect(jsonPath("$[0].faltante").value(0))
				.andExpect(jsonPath("$[0].opciones[0].loteId").value(reemplazo.toString()));
		mvc.perform(get("/api/v1/reservas-materiales/{id}", original).with(c.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$.estado").value("ACTIVA")).andExpect(jsonPath("$.loteVencimiento").isNotEmpty());
		String nueva = datosReservaCalidad(c, 10).replace(c.lote().toString(), reemplazo.toString());
		enviarAlta("reservas-materiales", nueva, c.inventario()).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("liberar")));
		enviarAlta("reservas-materiales/" + original + "/liberacion", "{\"motivo\":\"Reprogramación\"}", c.inventario())
				.andExpect(status().isOk());
		altaComo("reservas-materiales", nueva, c.inventario());
		mvc.perform(get(ruta, c.orden()).with(c.inventario())).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].reservada").value(10)).andExpect(jsonPath("$[0].coberturaUtilizable").value(10))
				.andExpect(jsonPath("$[0].pendiente").value(0)).andExpect(jsonPath("$[0].porLiberar").value(0));
	}

	@Test
	void reservasHu13CoberturaParcialMantieneElLimiteRegistrado() throws Exception {
		var c = prepararCalidadLote("hu13-mixta", false, 10);
		UUID segundo = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO lotes (id, articulo_id, area_id)
				SELECT ?, articulo_id, area_id FROM lotes WHERE id=?
				""", segundo, c.lote());
		altaComo("movimientos-inventario", datosMovimiento("ENTRADA", c.articulo(), c.almacen(), segundo, 10,
				UUID.randomUUID()), c.inventario());
		jdbc.update("UPDATE ordenes_produccion SET cantidad_objetivo=12 WHERE id=?", c.orden());
		altaComo("reservas-materiales", datosReservaCalidad(c, 4), c.inventario());
		altaComo("reservas-materiales", datosReservaCalidad(c, 5).replace(c.lote().toString(), segundo.toString()), c.inventario());
		jdbc.update("UPDATE lotes SET vencimiento=current_date-2 WHERE id=?", c.lote());
		mvc.perform(get("/api/v1/ordenes-produccion/{id}/materiales", c.orden()).with(c.inventario()))
				.andExpect(status().isOk()).andExpect(jsonPath("$[0].reservada").value(9))
				.andExpect(jsonPath("$[0].coberturaUtilizable").value(5)).andExpect(jsonPath("$[0].porLiberar").value(4))
				.andExpect(jsonPath("$[0].pendiente").value(7)).andExpect(jsonPath("$[0].disponible").value(5))
				.andExpect(jsonPath("$[0].faltante").value(2));
		enviarAlta("reservas-materiales", datosReservaCalidad(c, 4).replace(c.lote().toString(), segundo.toString()),
				c.inventario()).andExpect(status().isConflict());
		altaComo("reservas-materiales", datosReservaCalidad(c, 3).replace(c.lote().toString(), segundo.toString()), c.inventario());
	}
}
