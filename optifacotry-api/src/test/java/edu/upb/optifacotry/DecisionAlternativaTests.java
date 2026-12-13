package edu.upb.optifacotry;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "optifactory.integracion.monitor-activo=false")
@AutoConfigureMockMvc
@Transactional
class DecisionAlternativaTests {
    private static final String BASE = "/api/v1/evaluaciones-interrupcion";
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        TestPostgres.configure(registry, "OPTIFACTORY_HU28_TEST_DB_URL", POSTGRES);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired EntityManager entidades;

    private final UUID area = UUID.randomUUID();
    private final UUID areaAjena = UUID.randomUUID();
    private final UUID linea = UUID.randomUUID();
    private final UUID destino = UUID.randomUUID();
    private final UUID orden = UUID.randomUUID();
    private final UUID parada = UUID.randomUUID();
    private final UUID reserva = UUID.randomUUID();
    private final UUID supervisor = UUID.randomUUID();
    private final UUID segundoSupervisor = UUID.randomUUID();
    private final UUID operador = UUID.randomUUID();
    private final UUID ajeno = UUID.randomUUID();

    @BeforeEach
    void preparar() {
        jdbc.update("insert into areas (id,nombre,activo) values (?,'Área HU28',true),(?,'Área ajena HU28',true)", area, areaAjena);
        jdbc.update("insert into lineas (id,area_id,nombre,activo) values (?,?,'Original',true),(?,?,'Destino',true)",
                linea, area, destino, area);
        jdbc.update("""
                insert into ordenes_produccion (id,codigo,area_id,linea_id,estado,inicio_programado,fin_programado)
                values (?,?,?,?,'PAUSADA',current_timestamp - interval '1 day',current_timestamp + interval '1 day')
                """, orden, "HU28-" + orden, area, linea);
        jdbc.update("insert into paradas (id,orden_id,linea_id,inicio,descripcion) values (?,?,?,current_timestamp,'Interrupción HU28')",
                parada, orden, linea);
        jdbc.update("insert into reservas_materiales (id,orden_id,cantidad,estado) values (?,?,5,'PENDIENTE')", reserva, orden);
        cuenta(supervisor, area, "SUPERVISION_PRODUCCION");
        cuenta(segundoSupervisor, area, "SUPERVISION_PRODUCCION");
        cuenta(operador, area, "OPERACION");
        cuenta(ajeno, areaAjena, "SUPERVISION_PRODUCCION");
    }

    @Test
    void apruebaYConservaLaComparacionLaProgramacionYLasReservas() throws Exception {
        var original = guardarComparacion();
        String evaluacion = original.get("id").asText();
        String elegida = alternativa(original, 1);
        String ordenAntes = jdbc.queryForObject("select to_jsonb(o)::text from ordenes_produccion o where id=?", String.class, orden);
        String reservaAntes = jdbc.queryForObject("select to_jsonb(r)::text from reservas_materiales r where id=?", String.class, reserva);

        mvc.perform(get(BASE + "/{id}/decision", evaluacion).with(user(login(supervisor))))
                .andExpect(status().isNoContent());
        var datos = solicitud(elegida, "  El traslado reduce el tiempo de espera.  ")
                .put("aprobadoPor", operador.toString()).put("aprobadoEn", "2035-01-01T00:00:00Z");
        var decision = leer(aprobar(evaluacion, datos, supervisor).andExpect(status().isOk())
                .andExpect(jsonPath("$.evaluacionId").value(evaluacion))
                .andExpect(jsonPath("$.ordenId").value(orden.toString()))
                .andExpect(jsonPath("$.alternativaId").value(elegida))
                .andExpect(jsonPath("$.justificacion").value("El traslado reduce el tiempo de espera."))
                .andExpect(jsonPath("$.aprobadoPor").value(supervisor.toString()))
                .andExpect(jsonPath("$.aprobadoEn").isNotEmpty()).andReturn().getResponse());

        var consultada = leer(mvc.perform(get(BASE + "/{id}/decision", evaluacion).with(user(login(segundoSupervisor))))
                .andExpect(status().isOk()).andReturn().getResponse());
        assertThat(consultada).isEqualTo(decision);
        var comparacion = leer(mvc.perform(get(BASE + "/{id}/comparacion", evaluacion).with(user(login(supervisor))))
                .andExpect(status().isOk()).andReturn().getResponse());
        assertThat(comparacion.get("decision")).isEqualTo(decision);
        assertThat(comparacion.get("alternativas")).isEqualTo(original.get("alternativas"));
        assertThat(comparacion.get("contexto")).isEqualTo(original.get("contexto"));
        assertThat(jdbc.queryForObject("select to_jsonb(o)::text from ordenes_produccion o where id=?", String.class, orden))
                .isEqualTo(ordenAntes);
        assertThat(jdbc.queryForObject("select to_jsonb(r)::text from reservas_materiales r where id=?", String.class, reserva))
                .isEqualTo(reservaAntes);
        assertThat(jdbc.queryForObject("select count(*) from aplicaciones_alternativa where evaluacion_id=cast(? as uuid)",
                Integer.class, evaluacion)).isZero();

        var reintento = leer(aprobar(evaluacion, datos, segundoSupervisor).andExpect(status().isOk()).andReturn().getResponse());
        assertThat(reintento).isEqualTo(decision);
        aprobar(evaluacion, solicitud(alternativa(original, 0), "Nueva selección"), segundoSupervisor)
                .andExpect(status().isConflict());
    }

    @Test
    void exigeRolAreaCsrfJustificacionYUnaOpcionDeLaPropiaEvaluacion() throws Exception {
        var primera = guardarComparacion();
        var segunda = guardarComparacion();
        String id = primera.get("id").asText();
        var datos = solicitud(alternativa(primera, 0), "Esperar reparación");
        aprobar(id, datos, operador).andExpect(status().isForbidden());
        aprobar(id, datos, ajeno).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/{id}/decision", id).with(user(login(ajeno)))).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/{id}/decision", id).with(user(login(supervisor)))
                        .contentType(MediaType.APPLICATION_JSON).content(datos.toString()))
                .andExpect(status().isForbidden());
        aprobar(id, solicitud(alternativa(primera, 0), "   "), supervisor).andExpect(status().isBadRequest());
        aprobar(id, solicitud(alternativa(primera, 0), "a".repeat(2001)), supervisor).andExpect(status().isBadRequest());
        aprobar(id, solicitud(alternativa(segunda, 0), "Otra evaluación"), supervisor).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/{id}/decision", id).with(user(login(supervisor)))).andExpect(status().isNoContent());
    }

    @Test
    void rechazaAprobarSiFaltaUnaAlternativaDeLaComparacion() throws Exception {
        var comparacion = guardarComparacion();
        String id = comparacion.get("id").asText();
        String elegida = alternativa(comparacion, 0);
        jdbc.update("delete from alternativas where id=?", UUID.fromString(alternativa(comparacion, 1)));
        entidades.clear();

        mvc.perform(get(BASE + "/{id}/comparacion", id).with(user(login(supervisor))))
                .andExpect(status().isNotFound());
        aprobar(id, solicitud(elegida, "Esperar el repuesto"), supervisor)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("comparación completa")));
        mvc.perform(get(BASE + "/{id}/decision", id).with(user(login(supervisor))))
                .andExpect(status().isNoContent());
    }

    @Test
    void rechazaAprobarSiLosSupuestosGuardadosNoSePuedenRecuperar() throws Exception {
        var comparacion = guardarComparacion();
        String id = comparacion.get("id").asText();
        String elegida = alternativa(comparacion, 0);
        jdbc.update("""
                update alternativas set supuestos=jsonb_set(supuestos,'{contexto,ordenId}','"uuid inválido"'::jsonb)
                where id=?
                """, UUID.fromString(alternativa(comparacion, 1)));
        entidades.clear();

        mvc.perform(get(BASE + "/{id}/comparacion", id).with(user(login(supervisor))))
                .andExpect(status().isNotFound());
        aprobar(id, solicitud(elegida, "Esperar el repuesto"), supervisor)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("alternativas y supuestos")));
        mvc.perform(get(BASE + "/{id}/decision", id).with(user(login(supervisor))))
                .andExpect(status().isNoContent());
    }

    @Test
    void exigeCaracteresVisiblesEnLaJustificacion() throws Exception {
        var comparacion = guardarComparacion();
        String id = comparacion.get("id").asText();
        String elegida = alternativa(comparacion, 0);
        String invisibles = "\u00A0\u200B\u202E\u2060\uFE0F\u0301\u3164\u2800";
        aprobar(id, solicitud(elegida, invisibles), supervisor)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("contenido visible")));
        mvc.perform(get(BASE + "/{id}/decision", id).with(user(login(supervisor))))
                .andExpect(status().isNoContent());

        String visible = "Conviene el traslado por la revisión de producción.";
        aprobar(id, solicitud(elegida, visible), supervisor).andExpect(status().isOk())
                .andExpect(jsonPath("$.justificacion").value(visible));
    }

    @Test
    void informaYConservaUnaDecisionHistoricaIncompleta() throws Exception {
        var comparacion = guardarComparacion();
        String id = comparacion.get("id").asText();
        String elegida = alternativa(comparacion, 0);
        jdbc.update("""
                update evaluaciones_interrupcion set alternativa_elegida_id=?, justificacion='Decisión histórica'
                where id=?
                """, UUID.fromString(elegida), UUID.fromString(id));
        entidades.clear();
        String consulta = "select to_jsonb(e)::text from evaluaciones_interrupcion e where id=?";
        String anterior = jdbc.queryForObject(consulta, String.class, UUID.fromString(id));

        mvc.perform(get(BASE + "/{id}/decision", id).with(user(login(supervisor))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("incompleta o es inconsistente")));
        aprobar(id, solicitud(elegida, "Otra justificación"), supervisor)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("incompleta o es inconsistente")));
        mvc.perform(get(BASE + "/{id}/comparacion", id).with(user(login(supervisor))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alternativas.length()").value(2));
        assertThat(jdbc.queryForObject(consulta, String.class, UUID.fromString(id))).isEqualTo(anterior);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void dosAprobacionesConcurrentesConservanUnaSolaDecision() throws Exception {
        try {
            var comparacion = guardarComparacion();
            String id = comparacion.get("id").asText();
            var salida = new CountDownLatch(1);
            try (var executor = Executors.newFixedThreadPool(2)) {
                var primera = executor.submit(() -> {
                    salida.await();
                    return aprobar(id, solicitud(alternativa(comparacion, 0), "Esperar"), supervisor).andReturn().getResponse();
                });
                var segunda = executor.submit(() -> {
                    salida.await();
                    return aprobar(id, solicitud(alternativa(comparacion, 1), "Trasladar"), segundoSupervisor).andReturn().getResponse();
                });
                salida.countDown();
                var a = primera.get(15, TimeUnit.SECONDS);
                var b = segunda.get(15, TimeUnit.SECONDS);
                assertThat(List.of(a.getStatus(), b.getStatus())).containsExactlyInAnyOrder(200, 409);
                var ganadora = leer(a.getStatus() == 200 ? a : b);
                var vigente = leer(mvc.perform(get(BASE + "/{id}/decision", id).with(user(login(supervisor))))
                        .andExpect(status().isOk()).andReturn().getResponse());
                assertThat(vigente).isEqualTo(ganadora);
            }
        } finally {
            jdbc.update("""
                    update evaluaciones_interrupcion set alternativa_elegida_id=null
                    where orden_id=?
                    """, orden);
            jdbc.update("delete from alternativas where evaluacion_id in (select id from evaluaciones_interrupcion where orden_id=?)", orden);
            jdbc.update("delete from evaluaciones_interrupcion where orden_id=?", orden);
            jdbc.update("delete from reservas_materiales where id=?", reserva);
            jdbc.update("delete from paradas where id=?", parada);
            jdbc.update("delete from ordenes_produccion where id=?", orden);
            jdbc.update("delete from lineas where id in (?,?)", linea, destino);
            jdbc.update("delete from usuario_roles where usuario_id in (?,?,?,?)", supervisor, segundoSupervisor, operador, ajeno);
            jdbc.update("delete from usuarios where id in (?,?,?,?)", supervisor, segundoSupervisor, operador, ajeno);
            jdbc.update("delete from areas where id in (?,?)", area, areaAjena);
        }
    }

    private JsonNode guardarComparacion() throws Exception {
        var cuerpo = """
                {"ordenId":"%s","paradaId":"%s","alternativas":[
                  {"nombre":"Esperar","tipo":"ESPERAR_REPARACION","supuestos":"Llegará el repuesto"},
                  {"nombre":"Trasladar","tipo":"TRASLADAR_PRODUCCION","lineaId":"%s","supuestos":"Se hará el traslado"}
                ]}
                """.formatted(orden, parada, destino);
        return leer(mvc.perform(post(BASE + "/comparaciones").with(user(login(supervisor))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isCreated()).andReturn().getResponse());
    }

    private ResultActions aprobar(String evaluacion, JsonNode cuerpo, UUID actor) throws Exception {
        return mvc.perform(post(BASE + "/{id}/decision", evaluacion).with(user(login(actor))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo.toString()));
    }

    private String alternativa(JsonNode evaluacion, int indice) {
        return evaluacion.get("alternativas").get(indice).get("id").asText();
    }

    private tools.jackson.databind.node.ObjectNode solicitud(String alternativa, String justificacion) {
        return json.createObjectNode().put("alternativaId", alternativa).put("justificacion", justificacion);
    }

    private JsonNode leer(MockHttpServletResponse respuesta) throws Exception {
        return json.readTree(respuesta.getContentAsByteArray());
    }

    private String login(UUID id) {
        return "hu28-" + id;
    }

    private void cuenta(UUID id, UUID areaId, String rol) {
        jdbc.update("insert into usuarios (id,referencia_autenticacion,areas_ids,activo) values (?,?,ARRAY[cast(? as uuid)],true)",
                id, login(id), areaId);
        jdbc.update("""
                insert into usuario_roles (id,usuario_id,rol_id,asignado_en)
                select ?,?,id,current_timestamp - interval '1 day' from roles where codigo=?
                """, UUID.randomUUID(), id, rol);
    }
}
