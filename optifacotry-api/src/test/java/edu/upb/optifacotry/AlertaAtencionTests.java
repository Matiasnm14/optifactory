package edu.upb.optifacotry;

import edu.upb.optifacotry.service.ComunicacionFuenteService;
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
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.UUID;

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

@SpringBootTest(properties = "optifactory.integracion.monitor-activo=false")
@AutoConfigureMockMvc
@Transactional
class AlertaAtencionTests {
    private static final String BASE = "/api/v1/alertas";
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        TestPostgres.configure(registry, "OPTIFACTORY_HU25_TEST_DB_URL", POSTGRES);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entidades;
    @Autowired ComunicacionFuenteService comunicacion;

    final UUID area = UUID.randomUUID();
    final UUID otraArea = UUID.randomUUID();
    final UUID fuente = UUID.randomUUID();
    final UUID maquina = UUID.randomUUID();
    final UUID maquinaOtraArea = UUID.randomUUID();
    final UUID linea = UUID.randomUUID();
    final UUID otraLinea = UUID.randomUUID();
    final UUID supervisor = UUID.randomUUID();
    final UUID segundoSupervisor = UUID.randomUUID();

    @BeforeEach
    void prepararDatos() {
        jdbc.update("insert into areas (id,nombre,activo) values (?,'Área propia',true),(?,'Área ajena',true)",
                area, otraArea);
        jdbc.update("insert into lineas (id,area_id,activo) values (?,?,true),(?,?,true)",
                linea, area, otraLinea, otraArea);
        jdbc.update("""
                insert into fuentes_integracion (id,nombre,tipo,tiempo_maximo_silencio,ultima_comunicacion_valida)
                values (?,'Fuente HU25','SIMULADA',interval '1 minute',current_timestamp - interval '2 minutes')
                """, fuente);
        maquina(maquina, linea, true);
        maquina(maquinaOtraArea, otraLinea, true);
        maquina(UUID.randomUUID(), linea, false);
        maquina(UUID.randomUUID(), null, true);
        cuenta(supervisor, "supervisor", area, "SUPERVISION_PRODUCCION");
        cuenta(segundoSupervisor, "supervisor2", area, "SUPERVISION_PRODUCCION");
        cuenta(UUID.randomUUID(), "supervisor-ajeno", otraArea, "SUPERVISION_PRODUCCION");
        cuenta(UUID.randomUUID(), "operador", area, "OPERACION");
        cuenta(UUID.randomUUID(), "mantenimiento", area, "MANTENIMIENTO");
    }

    @Test
    void paradaGeneraAlertaConOrigenRecursoFechaYGravedad() throws Exception {
        UUID alerta = crearParada();
        mvc.perform(get("/alertas/").with(user("supervisor"))).andExpect(status().isOk())
                .andExpect(forwardedUrl("/alertas/index.html"));
        mvc.perform(get(BASE).with(user("supervisor")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(alerta.toString()))
                .andExpect(jsonPath("$.content[0].origen").value("PARADA_MAQUINA"))
                .andExpect(jsonPath("$.content[0].estado").value("ABIERTA"))
                .andExpect(jsonPath("$.content[0].gravedad").value("ALTA"))
                .andExpect(jsonPath("$.content[0].detalle.recurso").value("Envasadora"))
                .andExpect(jsonPath("$.content[0].detalle.eventoId").isNotEmpty())
                .andExpect(jsonPath("$.content[0].maquinaId").value(maquina.toString()))
                .andExpect(jsonPath("$.content[0].creadaEn").isNotEmpty());
        mvc.perform(get(BASE).with(user("operador"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(get(BASE + "/{id}", alerta).with(user("mantenimiento"))).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/{id}/acciones", alerta).with(user("supervisor-ajeno")))
                .andExpect(status().isNotFound());
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    }

    @Test
    void laPerdidaRespetaMaquinaAreaYDestinatariosYNoSeDuplica() throws Exception {
        crearParada();
        comunicacion.evaluar(fuente);
        comunicacion.evaluar(fuente);
        mvc.perform(get(BASE).with(user("mantenimiento")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].origen").value("PERDIDA_CONEXION"))
                .andExpect(jsonPath("$.content[0].gravedad").value("MEDIA"))
                .andExpect(jsonPath("$.content[0].maquinaId").value(maquina.toString()));
        mvc.perform(get(BASE).with(user("supervisor-ajeno")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].maquinaId").value(maquinaOtraArea.toString()));
        var alertaConexion = idAlerta(maquina, "PERDIDA_CONEXION");
        mvc.perform(post(BASE + "/{id}/reconocer", alertaConexion).with(user("mantenimiento")).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("RECONOCIDA"));
        comunicacion.registrarValida(fuente, Instant.now());
        mvc.perform(get(BASE + "/{id}", alertaConexion).with(user("supervisor")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("RECONOCIDA"));
        assertThat(jdbc.queryForObject("select count(*) from alertas where origen = 'PERDIDA_CONEXION'", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void conservaElRecursoHistoricoCuandoSeEliminaLaMaquina() throws Exception {
        comunicacion.evaluar(fuente);
        UUID alerta = idAlerta(maquina, "PERDIDA_CONEXION");
        jdbc.update("delete from maquinas where id = ?", maquina);
        entidades.clear();
        mvc.perform(get(BASE + "/{id}", alerta).with(user("supervisor"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.maquinaId").doesNotExist())
                .andExpect(jsonPath("$.detalle.recurso").value("Envasadora"))
                .andExpect(jsonPath("$.areaId").value(area.toString()));
    }

    @Test
    void reconocimientoAccionesYCierreConservanHistorialYResponsables() throws Exception {
        UUID alerta = crearParada();
        escribir(alerta, "acciones", "supervisor", "{\"descripcion\":\"Revisión\"}")
                .andExpect(status().isConflict());
        escribir(alerta, "cerrar", "supervisor", "{\"resultado\":\"Resuelta\"}")
                .andExpect(status().isConflict());
        mvc.perform(post(BASE + "/{id}/reconocer", alerta).with(user("supervisor")))
                .andExpect(status().isForbidden());
        escribir(alerta, "reconocer", "supervisor-ajeno", "{}").andExpect(status().isNotFound());
        escribir(alerta, "reconocer", "supervisor", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RECONOCIDA"))
                .andExpect(jsonPath("$.reconocidoPor").value(supervisor.toString()))
                .andExpect(jsonPath("$.reconocidoEn").isNotEmpty())
                .andExpect(jsonPath("$.cerradoEn").doesNotExist());
        escribir(alerta, "reconocer", "supervisor2", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.reconocidoPor").value(supervisor.toString()));
        escribir(alerta, "acciones", "supervisor2",
                "{\"descripcion\":\"  Revisó el equipo  \",\"responsableId\":\"" + supervisor + "\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.descripcion").value("Revisó el equipo"))
                .andExpect(jsonPath("$.responsableId").value(segundoSupervisor.toString()))
                .andExpect(jsonPath("$.realizadaEn").isNotEmpty());
        mvc.perform(get(BASE + "/{id}", alerta).with(user("supervisor"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RECONOCIDA"));
        escribir(alerta, "cerrar", "supervisor2", "{\"resultado\":\"   \"}").andExpect(status().isBadRequest());
        escribir(alerta, "cerrar", "supervisor2", "{\"resultado\":\"Equipo restablecido\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CERRADA"))
                .andExpect(jsonPath("$.resultadoCierre").value("Equipo restablecido"))
                .andExpect(jsonPath("$.cerradoPor").value(segundoSupervisor.toString()))
                .andExpect(jsonPath("$.cerradoEn").isNotEmpty());
        escribir(alerta, "cerrar", "supervisor", "{\"resultado\":\"Equipo restablecido\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.cerradoPor").value(segundoSupervisor.toString()));
        escribir(alerta, "cerrar", "supervisor", "{\"resultado\":\"Otro resultado\"}").andExpect(status().isConflict());
        escribir(alerta, "acciones", "supervisor", "{\"descripcion\":\"Agregar después del cierre\"}")
                .andExpect(status().isConflict());
        mvc.perform(get(BASE + "/{id}/acciones", alerta).with(user("supervisor")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].descripcion").value("Revisó el equipo"));
        mvc.perform(put(BASE + "/{id}", alerta).with(user("supervisor")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mvc.perform(delete(BASE + "/{id}", alerta).with(user("supervisor")).with(csrf()))
                .andExpect(status().isForbidden());
    }

    private UUID crearParada() throws Exception {
        mvc.perform(post("/api/v1/paradas").with(user("operador")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"maquinaId":"%s","inicio":"%s","descripcion":"Parada de prueba"}
                                """.formatted(maquina, Instant.now().minusSeconds(5))))
                .andExpect(status().isCreated());
        return idAlerta(maquina, "PARADA_MAQUINA");
    }

    private UUID idAlerta(UUID maquinaId, String origen) {
        entidades.flush();
        return jdbc.queryForObject("select id from alertas where maquina_id = ? and origen = ?", UUID.class,
                maquinaId, origen);
    }

    private void maquina(UUID id, UUID lineaId, boolean activa) {
        jdbc.update("""
                insert into maquinas (id,codigo,nombre,linea_id,fuente_id,activo)
                values (?,?,'Envasadora',?,?,?)
                """, id, "HU25-" + id, lineaId, fuente, activa);
    }

    private void cuenta(UUID id, String nombre, UUID areaId, String rol) {
        jdbc.update("""
                insert into usuarios (id,referencia_autenticacion,areas_ids,activo)
                values (?,?,ARRAY[cast(? as uuid)],true)
                """, id, nombre, areaId);
        jdbc.update("""
                insert into usuario_roles (id,usuario_id,rol_id,asignado_en)
                select ?,?,id,current_timestamp - interval '1 day' from roles where codigo = ?
                """, UUID.randomUUID(), id, rol);
    }

    private ResultActions escribir(UUID id, String path, String cuenta, String body) throws Exception {
        return mvc.perform(post(BASE + "/{id}/" + path, id).with(user(cuenta)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
