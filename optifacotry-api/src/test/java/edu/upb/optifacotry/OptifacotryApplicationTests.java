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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"optifactory.security.bootstrap-admin=administrador",
		"spring.security.user.name=administrador",
		"spring.security.user.password=clave-de-prueba"
})
@AutoConfigureMockMvc
@Testcontainers
class OptifacotryApplicationTests {

	@Container
	@ServiceConnection
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

	@Autowired
	MockMvc mvc;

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
		String orden = altaComo("ordenes-produccion", datosOrden("PAR-ORD-" + UUID.randomUUID(), linea), usuario)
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
		String operacion = alta("operaciones-producto", """
				{"versionId":"%s","nombre":"Corte","secuencia":1}
				""".formatted(version)).path("id").asText();
		String datos = """
				{"operacionId":"%s","maquinaId":"%s","lineaId":"%s","capacidadCantidad":"12.5",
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
		String datosCompatible = """
				{"maquinaId":"%s","lineaId":"%s"}
				""".formatted(maquina, linea);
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
		enviarAlta("ordenes-produccion", datosOrden("ORD-" + UUID.randomUUID(), linea), user("operador"))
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
		String esquema = "roles_legacy_test";
		var migraciones = Flyway.configure()
				.dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
				.schemas(esquema).defaultSchema(esquema)
				.locations("classpath:db/migration");
		migraciones.target(MigrationVersion.fromVersion("2")).load().migrate();
		UUID usuario = UUID.randomUUID();
		UUID rol = UUID.randomUUID();
		jdbc.update("INSERT INTO roles_legacy_test.usuarios (id, activo) VALUES (?, true)", usuario);
		jdbc.update("INSERT INTO roles_legacy_test.roles (id, codigo) VALUES (?, 'ADMIN')", rol);
		for (int i = 0; i < 2; i++) {
			jdbc.update("""
					INSERT INTO roles_legacy_test.usuario_roles (id, usuario_id, rol_id, asignado_en)
					VALUES (?, ?, ?, current_timestamp)
					""", UUID.randomUUID(), usuario, rol);
		}

		migraciones.target(MigrationVersion.LATEST).load().migrate();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM roles_legacy_test.usuario_roles", Long.class)).isEqualTo(2);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM roles_legacy_test.usuario_roles WHERE retirado_en IS NULL
				""", Long.class)).isZero();
	}

	@Test
	void aplicaRolYAreaATotalesIdentificadoresYEscrituras() throws Exception {
		String otraArea = altaArea("Área de órdenes ajena");
		String supervisor = altaUsuario("supervisor-otra-area", otraArea, true);
		asignarRol(supervisor, "SUPERVISION_PRODUCCION");
		asignarRol(supervisor, "RESPONSABLE_MANTENIMIENTO");
		String operador = altaUsuario("solo-operacion", areaPruebas, true);
		asignarRol(operador, "OPERACION");
		String lineaPropia = alta("lineas", """
				{"nombre":"Línea propia","areaId":"%s"}
				""".formatted(areaPruebas)).path("id").asText();
		RequestPostProcessor supervisorAjeno = user("supervisor-otra-area");
		String lineaAjena = deserializar(enviarAlta("lineas", """
				{"nombre":"Línea ajena","areaId":"%s"}
				""".formatted(otraArea), supervisorAjeno).andExpect(status().isCreated())).path("id").asText();
		String propia = alta("ordenes-produccion", datosOrden("PROPIA", lineaPropia)).path("id").asText();
		String ajena = deserializar(enviarAlta("ordenes-produccion", datosOrden("AJENA", lineaAjena), supervisorAjeno)
				.andExpect(status().isCreated())).path("id").asText();
		mvc.perform(get("/api/v1/ordenes-produccion").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/ordenes-produccion").with(user("solo-operacion")).param("size", "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].id").value(propia));
		mvc.perform(get("/api/v1/ordenes-produccion/{id}", ajena).with(user("solo-operacion")))
				.andExpect(status().isNotFound());
		enviarAlta("ordenes-produccion", datosOrden("SIN-ROL", lineaPropia), user("solo-operacion"))
				.andExpect(status().isForbidden());
		enviarAlta("ordenes-produccion", datosOrden("SIN-AREA", lineaAjena), user("operador"))
				.andExpect(status().isForbidden());
		enviarAlta("ordenes-produccion", datosOrden("SIN-LINEA-VALIDA", UUID.randomUUID().toString()), user("operador"))
				.andExpect(status().isConflict());
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", ajena).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosOrden("AJENA", lineaPropia)))
				.andExpect(status().isForbidden());
		mvc.perform(put("/api/v1/ordenes-produccion/{id}", propia).with(user("operador")).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content(datosOrden("PROPIA", lineaAjena)))
				.andExpect(status().isForbidden());

		String avance = deserializar(enviarAlta("registros-produccion", """
				{"lineaId":"%s","total":4}
				""".formatted(lineaPropia), user("solo-operacion")).andExpect(status().isCreated())).path("id").asText();
		mvc.perform(delete("/api/v1/registros-produccion/{id}", avance).with(user("solo-operacion")).with(csrf()))
				.andExpect(status().isForbidden());

		String parada = UUID.randomUUID().toString();
		jdbc.update("INSERT INTO paradas (id, linea_id, orden_id) VALUES (?, ?, ?)",
				UUID.fromString(parada), UUID.fromString(lineaPropia), UUID.fromString(ajena));
		mvc.perform(get("/api/v1/paradas/{id}", parada).with(user("operador")))
				.andExpect(status().isNotFound());
		enviarAlta("paradas", """
				{"lineaId":"%s","ordenId":"%s"}
				""".formatted(lineaPropia, ajena), user("operador")).andExpect(status().isForbidden());
	}

	private static String datosOrden(String codigo, String linea) {
		return """
				{"codigo":"%s","lineaId":"%s"}
				""".formatted(codigo, linea);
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

}
