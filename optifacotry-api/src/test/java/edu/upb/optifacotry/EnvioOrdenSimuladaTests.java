package edu.upb.optifacotry;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EnvioOrdenSimuladaTests {
    private static final String BASE = "/api/v1/integracion/simulada/ordenes";
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        TestPostgres.configure(registry, "OPTIFACTORY_HU24_TEST_DB_URL", POSTGRES);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired EntityManager entityManager;

    private final UUID area = UUID.randomUUID();
    private final UUID linea = UUID.randomUUID();
    private final UUID fuente = UUID.randomUUID();
    private final UUID maquina = UUID.randomUUID();
    private final UUID orden = UUID.randomUUID();
    private final UUID producto = UUID.randomUUID();
    private final UUID version = UUID.randomUUID();
    private final UUID supervisor = UUID.randomUUID();
    private final String usuario = "hu24-" + supervisor;

    @BeforeEach
    void datosDePrueba() {
        jdbc.update("insert into areas (id,nombre,activo) values (?, 'HU24', true)", area);
        jdbc.update("insert into lineas (id,area_id,activo) values (?,?,true)", linea, area);
        jdbc.update("insert into fuentes_integracion (id,tipo) values (?, 'SIMULADA')", fuente);
        jdbc.update("""
                insert into maquinas (id,codigo,linea_id,fuente_id,identificador_externo,activo)
                values (?,?,?,?,'SIM-01',true)
                """, maquina, "M-" + maquina, linea, fuente);
        jdbc.update("insert into productos (id,nombre) values (?, 'Prueba')", producto);
        jdbc.update("insert into versiones_producto (id,producto_id,version) values (?,?,1)", version, producto);
        jdbc.update("""
                insert into ordenes_produccion (id,codigo,version_id,cantidad_objetivo,fecha_objetivo,area_id,estado)
                values (?,?,?,12.5,'2026-12-30',?,'BORRADOR')
                """, orden, "O-" + orden, version, area);
        registrarUsuario(supervisor, usuario, area, "SUPERVISION_PRODUCCION");
    }

    @Test
    void preparaCorrelacionYRegistraRecepcionSinIniciarProduccion() throws Exception {
        mvc.perform(get("/integracion/ordenes/").with(user(usuario)))
                .andExpect(status().isOk()).andExpect(forwardedUrl("/integracion/ordenes/index.html"));
        mvc.perform(get(BASE + "/maquinas").with(user(usuario)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(maquina.toString()));

        var pendiente = preparar(maquina).andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("PENDIENTE_DE_ENVIO"))
                .andExpect(jsonPath("$.enviadoEn").doesNotExist())
                .andExpect(jsonPath("$.contenido.ordenId").value(orden.toString()))
                .andExpect(jsonPath("$.contenido.productoId").value(producto.toString()))
                .andExpect(jsonPath("$.contenido.versionId").value(version.toString()))
                .andExpect(jsonPath("$.contenido.maquinaId").value(maquina.toString()))
                .andExpect(jsonPath("$.contenido.fuenteId").value(fuente.toString()))
                .andExpect(jsonPath("$.contenido.identificadorExterno").value("SIM-01"))
                .andExpect(jsonPath("$.contenido.cantidadObjetivo").value(12.5))
                .andExpect(jsonPath("$.contenido.fechaObjetivo").value("2026-12-30")).andReturn();
        var datos = json.readTree(pendiente.getResponse().getContentAsByteArray());
        var id = UUID.fromString(datos.get("id").asText());
        String correlacion = datos.get("correlacion").asText();
        assertThat(pendiente.getResponse().getHeader("Location")).endsWith(BASE + "/" + id);

        enviar(id, "RECEPCION", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RECIBIDA"))
                .andExpect(jsonPath("$.respuesta.estado").value("RECIBIDA"))
                .andExpect(jsonPath("$.contenido.correlacion").value(correlacion))
                .andExpect(jsonPath("$.respuesta.correlacion").value(correlacion))
                .andExpect(jsonPath("$.enviadoEn").isNotEmpty())
                .andExpect(jsonPath("$.respondidoEn").isNotEmpty());
        mvc.perform(get(BASE + "/{id}", id).with(user(usuario)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("RECIBIDA"));

        assertThat(jdbc.queryForObject("select estado from ordenes_produccion where id = ?", String.class, orden))
                .isEqualTo("BORRADOR");
        assertThat(jdbc.queryForObject("select count(*) from historial_estados_operativos where maquina_id = ?",
                Integer.class, maquina)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from mensajes_recibidos where maquina_id = ?",
                Integer.class, maquina)).isZero();
    }

    @Test
    void registraRechazosYCalculaElVencimientoSinInventarUnaRespuesta() throws Exception {
        UUID rechazo = idPreparado();
        enviar(rechazo, "RECEPCION", "Texto incompatible").andExpect(status().isBadRequest());
        enviar(rechazo, "RECHAZO", "  Capacidad insuficiente  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RECHAZADA"))
                .andExpect(jsonPath("$.motivo").value("Capacidad insuficiente"))
                .andExpect(jsonPath("$.respuesta.motivo").value("Capacidad insuficiente"));
        enviar(idPreparado(), "RECHAZO", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RECHAZADA"))
                .andExpect(jsonPath("$.motivo").doesNotExist());

        UUID silencio = idPreparado();
        enviar(silencio, "SIN_RESPUESTA", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ENVIADA"))
                .andExpect(jsonPath("$.venceEn").isNotEmpty())
                .andExpect(jsonPath("$.respuesta").doesNotExist());
        entityManager.flush();
        jdbc.update("""
                update envios_ordenes set enviado_en = current_timestamp - interval '40 seconds',
                    vence_en = current_timestamp - interval '10 seconds' where id = ?
                """, silencio);
        entityManager.clear();
        mvc.perform(get(BASE + "/{id}", silencio).with(user(usuario)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("SIN_CONFIRMACION"))
                .andExpect(jsonPath("$.respuesta").doesNotExist())
                .andExpect(jsonPath("$.respondidoEn").doesNotExist())
                .andExpect(jsonPath("$.motivo").doesNotExist());
        mvc.perform(get(BASE + "/maquinas/{id}", maquina).with(user(usuario)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.estado == 'SIN_CONFIRMACION')].id").value(silencio.toString()));
        enviar(silencio, "RECEPCION", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("SIN_CONFIRMACION"));
        assertThat(jdbc.queryForObject("select count(distinct correlacion) from envios_ordenes where maquina_id = ?",
                Integer.class, maquina)).isEqualTo(3);
    }

    @Test
    void protegeAreasCsrfYDestinoYConservaElCrudAnterior() throws Exception {
        UUID otraArea = UUID.randomUUID();
        jdbc.update("insert into areas (id) values (?)", otraArea);
        registrarUsuario(UUID.randomUUID(), "hu24-ajeno", otraArea, "SUPERVISION_PRODUCCION");
        registrarUsuario(UUID.randomUUID(), "hu24-operador", area, "OPERACION");

        mvc.perform(post(BASE).with(user(usuario)).contentType(MediaType.APPLICATION_JSON)
                .content(solicitud(maquina))).andExpect(status().isForbidden());
        mvc.perform(post(BASE).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(solicitud(maquina))).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE).with(user("hu24-ajeno")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(solicitud(maquina))).andExpect(status().isForbidden());
        mvc.perform(post(BASE).with(user("hu24-operador")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(solicitud(maquina))).andExpect(status().isForbidden());
        preparar(UUID.randomUUID()).andExpect(status().isNotFound());
        UUID otraLinea = UUID.randomUUID();
        jdbc.update("insert into lineas (id,area_id) values (?,?)", otraLinea, area);
        jdbc.update("update ordenes_produccion set linea_id = ? where id = ?", otraLinea, orden);
        entityManager.clear();
        preparar(maquina).andExpect(status().isConflict());
        jdbc.update("update ordenes_produccion set linea_id = ? where id = ?", linea, orden);
        entityManager.clear();

        UUID envio = idPreparado();
        mvc.perform(get(BASE + "/{id}", envio).with(user("hu24-ajeno"))).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/maquinas/{id}", maquina).with(user("hu24-ajeno")))
                .andExpect(status().isForbidden());
        entityManager.flush();
        jdbc.update("update maquinas set identificador_externo = 'OTRO' where id = ?", maquina);
        entityManager.clear();
        enviar(envio, "RECEPCION", null).andExpect(status().isConflict());
        mvc.perform(get(BASE + "/{id}", envio).with(user(usuario)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("PENDIENTE_DE_ENVIO"));

        String crud = "/api/v1/envios-ordenes";
        mvc.perform(get(crud + "/{id}", envio).with(user(usuario))).andExpect(status().isNotFound());
        mvc.perform(put(crud + "/{id}", envio).with(user(usuario)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
        mvc.perform(delete(crud + "/{id}", envio).with(user(usuario)).with(csrf())).andExpect(status().isNotFound());

        UUID legado = UUID.randomUUID();
        jdbc.update("insert into envios_ordenes (id,orden_id,estado) values (?,?,'LEGADO')", legado, orden);
        mvc.perform(get(crud + "/{id}", legado).with(user(usuario)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("LEGADO"));
        mvc.perform(get(BASE + "/{id}", legado).with(user(usuario))).andExpect(status().isNotFound());
        mvc.perform(delete(crud + "/{id}", legado).with(user(usuario)).with(csrf())).andExpect(status().isNoContent());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void transmiteUnaSolaVezSiDosSolicitudesCompiten() throws Exception {
        try {
            UUID id = idPreparado();
            var inicio = new CountDownLatch(1);
            try (var executor = Executors.newFixedThreadPool(2)) {
                var recepcion = executor.submit(() -> {
                    inicio.await();
                    return enviar(id, "RECEPCION", null).andExpect(status().isOk())
                            .andReturn().getResponse().getContentAsString();
                });
                var rechazo = executor.submit(() -> {
                    inicio.await();
                    return enviar(id, "RECHAZO", "Prueba concurrente").andExpect(status().isOk())
                            .andReturn().getResponse().getContentAsString();
                });
                inicio.countDown();
                var primero = json.readTree(recepcion.get(10, TimeUnit.SECONDS));
                var segundo = json.readTree(rechazo.get(10, TimeUnit.SECONDS));
                assertThat(primero).isEqualTo(segundo);
                assertThat(primero.get("estado").asText()).isIn("RECIBIDA", "RECHAZADA");
                assertThat(primero.get("respuesta").get("correlacion")).isEqualTo(primero.get("correlacion"));
            }
            assertThat(jdbc.queryForObject("select count(*) from envios_ordenes where maquina_id = ?",
                    Integer.class, maquina)).isEqualTo(1);
        } finally {
            jdbc.update("delete from envios_ordenes where orden_id = ?", orden);
            jdbc.update("delete from usuario_roles where usuario_id = ?", supervisor);
            jdbc.update("delete from usuarios where id = ?", supervisor);
            jdbc.update("delete from ordenes_produccion where id = ?", orden);
            jdbc.update("delete from versiones_producto where id = ?", version);
            jdbc.update("delete from productos where id = ?", producto);
            jdbc.update("delete from maquinas where id = ?", maquina);
            jdbc.update("delete from fuentes_integracion where id = ?", fuente);
            jdbc.update("delete from lineas where id = ?", linea);
            jdbc.update("delete from areas where id = ?", area);
        }
    }

    private void registrarUsuario(UUID id, String nombre, UUID areaId, String rol) {
        jdbc.update("""
                insert into usuarios (id,referencia_autenticacion,areas_ids,activo)
                values (?,?,ARRAY[cast(? as uuid)],true)
                """, id, nombre, areaId);
        jdbc.update("""
                insert into usuario_roles (id,usuario_id,rol_id,asignado_en)
                select ?,?,id,current_timestamp - interval '1 day' from roles where codigo = ?
                """, UUID.randomUUID(), id, rol);
    }

    private String solicitud(UUID maquinaId) {
        return """
                {"ordenId":"%s","maquinaId":"%s"}
                """.formatted(orden, maquinaId);
    }

    private ResultActions preparar(UUID maquinaId) throws Exception {
        return mvc.perform(post(BASE).with(user(usuario)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(solicitud(maquinaId)));
    }

    private UUID idPreparado() throws Exception {
        var respuesta = preparar(maquina).andExpect(status().isCreated()).andReturn().getResponse();
        return UUID.fromString(json.readTree(respuesta.getContentAsByteArray()).get("id").asText());
    }

    private ResultActions enviar(UUID id, String escenario, String motivo) throws Exception {
        var datos = json.createObjectNode().put("escenario", escenario).put("motivo", motivo);
        return mvc.perform(post(BASE + "/{id}/enviar", id).with(user(usuario)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(datos.toString()));
    }
}
