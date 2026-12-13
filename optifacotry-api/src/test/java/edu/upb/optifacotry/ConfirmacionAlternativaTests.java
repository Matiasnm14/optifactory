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
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "optifactory.integracion.monitor-activo=false")
@AutoConfigureMockMvc
@Transactional
class ConfirmacionAlternativaTests {
    private static final String BASE = "/api/v1/evaluaciones-interrupcion";
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        TestPostgres.configure(registry, "OPTIFACTORY_HU39_TEST_DB_URL", POSTGRES);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entidades;
    @Autowired JsonMapper json;

    private final UUID area = UUID.randomUUID();
    private final UUID linea = UUID.randomUUID();
    private final UUID destino = UUID.randomUUID();
    private final UUID maquinaDestino = UUID.randomUUID();
    private final UUID orden = UUID.randomUUID();
    private final UUID parada = UUID.randomUUID();
    private final UUID supervisor = UUID.randomUUID();
    private final UUID reserva = UUID.randomUUID();
    private final Instant inicio = Instant.now().truncatedTo(ChronoUnit.DAYS).plus(2, ChronoUnit.DAYS).plusSeconds(54000);

    @BeforeEach
    void preparar() {
        UUID ajena = UUID.randomUUID();
        jdbc.update("insert into areas (id,nombre,activo) values (?,'Propia HU39',true),(?,'Ajena HU39',true)", area, ajena);
        cuenta(supervisor, area, "hu39-supervisor", "SUPERVISION_PRODUCCION");
        cuenta(UUID.randomUUID(), ajena, "hu39-ajeno", "SUPERVISION_PRODUCCION");
        cuenta(UUID.randomUUID(), area, "hu39-operador", "OPERACION");

        jdbc.update("""
                insert into lineas (id,area_id,nombre,activo,capacidad,unidad_capacidad,periodo_capacidad,dotacion_minima)
                values (?,?,'Original',true,100,'unidades',interval '1 hour',0),
                       (?,?,'Destino',true,100,'unidades',interval '1 hour',0)
                """, linea, area, destino, area);
        UUID maquina = UUID.randomUUID();
        jdbc.update("insert into maquinas (id,linea_id,nombre,activo) values (?,?,'Original',true),(?,?,'Destino',true)",
                maquina, linea, maquinaDestino, destino);
        UUID producto = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID operacion = UUID.randomUUID();
        UUID operacionOrden = UUID.randomUUID();
        UUID turno = UUID.randomUUID();
        jdbc.update("insert into productos (id,nombre,unidad,activo) values (?,'Producto HU39','unidades',true)", producto);
        jdbc.update("insert into versiones_producto (id,producto_id,version) values (?,?,1)", version, producto);
        jdbc.update("insert into operaciones_producto (id,version_id,nombre,secuencia) values (?,?,'Envasar',1)", operacion, version);
        jdbc.update("insert into recursos_compatibles (id,operacion_id,maquina_id) values (?,?,?),(?,?,?)",
                UUID.randomUUID(), operacion, maquina, UUID.randomUUID(), operacion, maquinaDestino);
        jdbc.update("insert into turnos (id,nombre,inicio,fin) values (?,'Turno HU39','06:00','18:00')", turno);
        jdbc.update("""
                insert into ordenes_produccion
                  (id,codigo,version_id,area_id,linea_id,turno_id,cantidad_objetivo,estado,inicio_programado,fin_programado)
                values (?,?,?,?,?,?,100,'PAUSADA',?,?)
                """, orden, "HU39-" + orden, version, area, linea, turno,
                Timestamp.from(inicio.minusSeconds(7200)), Timestamp.from(inicio.plusSeconds(1800)));
        jdbc.update("insert into operaciones_orden (id,orden_id,operacion_producto_id,secuencia) values (?,?,?,1)",
                operacionOrden, orden, operacion);
        jdbc.update("update ordenes_produccion set operacion_consolidacion_id=? where id=?", operacionOrden, orden);
        jdbc.update("""
                insert into reportes_avance_orden (id,orden_id,operacion_orden_id,linea_id,turno_id,revision,
                clave_operacion,procesadas,aceptadas,rechazadas,pendientes,resultado_final,descripcion,responsable_id,registrado_en)
                values (?,?,?,?,?,1,?,40,40,0,0,false,'Avance de prueba',?,current_timestamp)
                """, UUID.randomUUID(), orden, operacionOrden, linea, turno, UUID.randomUUID(), supervisor);
        jdbc.update("insert into paradas (id,maquina_id,linea_id,orden_id,inicio,descripcion) values (?,?,?,?,now(),'Parada de prueba')",
                parada, maquina, linea, orden);

        UUID articulo = UUID.randomUUID();
        UUID almacen = UUID.randomUUID();
        jdbc.update("insert into articulos (id,nombre,unidad,activo,requiere_lote) values (?,'Material HU39','kg',true,false)", articulo);
        jdbc.update("insert into almacenes (id,nombre,activo) values (?,'Almacén HU39',true)", almacen);
        jdbc.update("insert into materiales_requeridos (id,operacion_id,articulo_id,cantidad_por_unidad) values (?,?,?,2)",
                UUID.randomUUID(), operacion, articulo);
        jdbc.update("""
                insert into movimientos_inventario (id,tipo,articulo_id,almacen_id,cantidad,registrado_en)
                values (?,'ENTRADA',?,?,200,now())
                """, UUID.randomUUID(), articulo, almacen);
        jdbc.update("""
                insert into reservas_materiales (id,orden_id,articulo_id,almacen_id,cantidad,estado)
                values (?,?,?,?,120,'ACTIVA')
                """, reserva, orden, articulo, almacen);
    }

    @Test
    void previsualizaYAplicaUnaVezConHistorialYConservaLaPausa() throws Exception {
        String id = comparar(true);
        var vista = vista(id).andExpect(status().isOk())
                .andExpect(jsonPath("$.anterior.lineaId").value(linea.toString()))
                .andExpect(jsonPath("$.propuesta.lineaId").value(destino.toString()))
                .andExpect(jsonPath("$.maquinas[0].disponibles[0]").value(maquinaDestino.toString()))
                .andExpect(jsonPath("$.materiales[0].cubierta").value(120));
        String firma = leer(vista).path("confirmacion").asText();
        assertThat(firma).hasSize(64);
        assertThat(jdbc.queryForObject("select linea_id from ordenes_produccion where id=?", UUID.class, orden)).isEqualTo(linea);

        var aplicada = leer(aplicar(id, firma).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("APLICADA"))
                .andExpect(jsonPath("$.responsableId").value(supervisor.toString()))
                .andExpect(jsonPath("$.cambios[0].estado").value("REALIZADO")));
        assertThat(leer(aplicar(id, firma).andExpect(status().isOk()))).isEqualTo(aplicada);
        assertThat(leer(mvc.perform(get(BASE + "/{id}/aplicacion", id).with(user("hu39-supervisor")))
                .andExpect(status().isOk()))).isEqualTo(aplicada);

        assertThat(jdbc.queryForObject("select linea_id from ordenes_produccion where id=?", UUID.class, orden)).isEqualTo(destino);
        assertThat(jdbc.queryForObject("select estado from ordenes_produccion where id=?", String.class, orden)).isEqualTo("PAUSADA");
        assertThat(jdbc.queryForObject("select estado from reservas_materiales where id=?", String.class, reserva)).isEqualTo("ACTIVA");
        assertThat(jdbc.queryForObject("""
                select detalle->>'aplicacionAlternativaId' from eventos_orden where orden_id=? and tipo='ORDEN_REPROGRAMADA'
                """, String.class, orden)).isEqualTo(aplicada.path("id").asText());
    }

    @Test
    void detectaReservasPerdidasDespuesDePrevisualizarYConservaProgramacion() throws Exception {
        String id = comparar(true);
        String firma = leer(vista(id).andExpect(status().isOk())).path("confirmacion").asText();
        assertThat(firma).hasSize(64);
        jdbc.update("update reservas_materiales set estado='CANCELADA' where id=?", reserva);
        entidades.clear();
        aplicar(id, firma).andExpect(status().isConflict())
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.cambios[0].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.cambios[1].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.restricciones").isNotEmpty());
        assertThat(jdbc.queryForObject("select linea_id from ordenes_produccion where id=?", UUID.class, orden)).isEqualTo(linea);
        var pendiente = leer(vista(id).andExpect(status().isOk()));
        assertThat(pendiente.path("restricciones").isEmpty()).isFalse();
        assertThat(pendiente.path("confirmacion").isNull()).isTrue();
    }

    @Test
    void bloqueaAnteUnaMaquinaInhabilitadaYPersonalSinVerificar() throws Exception {
        String id = comparar(true);
        jdbc.update("update lineas set dotacion_minima=null where id=?", destino);
        entidades.clear();
        vista(id).andExpect(status().isOk()).andExpect(jsonPath("$.datosNoVerificables.PERSONAL").isNotEmpty());
        jdbc.update("update maquinas set activo=false where id=?", maquinaDestino);
        entidades.clear();
        vista(id).andExpect(status().isOk()).andExpect(jsonPath("$.restricciones.COMPATIBILIDAD").isNotEmpty())
                .andExpect(jsonPath("$.confirmacion").isEmpty());
    }

    @Test
    void exigeAprobacionAlcanceRolYCsrf() throws Exception {
        String id = comparar(false);
        vista(id).andExpect(status().isConflict());
        aplicar(id, "a".repeat(64)).andExpect(status().isConflict());
        mvc.perform(get(BASE + "/{id}/aplicacion/previsualizacion", id).with(user("hu39-ajeno")))
                .andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/{id}/aplicacion/previsualizacion", id).with(user("hu39-operador")))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/{id}/aplicacion", id).with(user("hu39-supervisor"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    }

    private String comparar(boolean aprobar) throws Exception {
        String solicitud = """
                {"ordenId":"%s","paradaId":"%s","alternativas":[
                   {"nombre":"Esperar","tipo":"ESPERAR_REPARACION","supuestos":"Reparación"},
                   {"nombre":"Trasladar","tipo":"TRASLADAR_PRODUCCION","lineaId":"%s","disponibleDesde":"%s","supuestos":"Traslado"}
                ]}
                """.formatted(orden, parada, destino, inicio);
        var comparacion = leer(mvc.perform(post(BASE + "/comparaciones").with(user("hu39-supervisor")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(solicitud)).andExpect(status().isCreated()));
        String id = comparacion.path("id").asText();
        if (aprobar) {
            var datos = json.createObjectNode().put("alternativaId", comparacion.path("alternativas").get(1).path("id").asText())
                    .put("justificacion", "Trasladar a la línea disponible");
            mvc.perform(post(BASE + "/{id}/decision", id).with(user("hu39-supervisor")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(datos.toString())).andExpect(status().isOk());
        }
        entidades.flush();
        entidades.clear();
        return id;
    }

    private ResultActions vista(String id) throws Exception {
        return mvc.perform(get(BASE + "/{id}/aplicacion/previsualizacion", id).with(user("hu39-supervisor")));
    }

    private ResultActions aplicar(String id, String firma) throws Exception {
        return mvc.perform(post(BASE + "/{id}/aplicacion", id).with(user("hu39-supervisor")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("confirmacion", firma).toString()));
    }

    private JsonNode leer(ResultActions respuesta) throws Exception {
        return json.readTree(respuesta.andReturn().getResponse().getContentAsByteArray());
    }

    private void cuenta(UUID id, UUID areaId, String login, String rol) {
        jdbc.update("insert into usuarios (id,referencia_autenticacion,areas_ids,activo) values (?,?,ARRAY[cast(? as uuid)],true)",
                id, login, areaId);
        jdbc.update("""
                insert into usuario_roles (id,usuario_id,rol_id,asignado_en)
                select ?,?,id,current_timestamp - interval '1 day' from roles where codigo=?
                """, UUID.randomUUID(), id, rol);
    }
}
