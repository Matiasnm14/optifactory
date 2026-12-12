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
class ComparacionInterrupcionTests {
    private static final String BASE = "/api/v1/evaluaciones-interrupcion";
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        TestPostgres.configure(registry, "OPTIFACTORY_HU27_TEST_DB_URL", POSTGRES);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entidades;
    @Autowired JsonMapper json;

    private final UUID area = UUID.randomUUID();
    private final UUID areaAjena = UUID.randomUUID();
    private final UUID linea = UUID.randomUUID();
    private final UUID destino = UUID.randomUUID();
    private final UUID destinoAjeno = UUID.randomUUID();
    private final UUID maquina = UUID.randomUUID();
    private final UUID maquinaDestino = UUID.randomUUID();
    private final UUID orden = UUID.randomUUID();
    private final UUID parada = UUID.randomUUID();
    private final UUID supervisor = UUID.randomUUID();
    private final UUID version = UUID.randomUUID();
    private final UUID operacion = UUID.randomUUID();
    private final UUID operacionOrden = UUID.randomUUID();
    private final UUID turno = UUID.randomUUID();
    private final UUID reserva = UUID.randomUUID();
    private final Instant inicio = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(3600);

    @BeforeEach
    void preparar() {
        jdbc.update("insert into areas (id,nombre,activo) values (?,'HU27 propia',true),(?,'HU27 ajena',true)", area, areaAjena);
        linea(linea, area, "Línea original", 30);
        linea(destino, area, "Línea de destino", 60);
        linea(destinoAjeno, areaAjena, "Línea ajena", 60);
        jdbc.update("insert into maquinas (id,linea_id,nombre,activo) values (?,?, 'Equipo original',true),(?,?, 'Equipo de destino',true)",
                maquina, linea, maquinaDestino, destino);
        cuenta(supervisor, area, "hu27-supervisor", "SUPERVISION_PRODUCCION");
        cuenta(UUID.randomUUID(), areaAjena, "hu27-ajeno", "SUPERVISION_PRODUCCION");
        cuenta(UUID.randomUUID(), area, "hu27-operador", "OPERACION");

        UUID producto = UUID.randomUUID();
        jdbc.update("insert into productos (id,nombre,unidad,activo) values (?,'Producto HU27','unidades',true)", producto);
        jdbc.update("insert into versiones_producto (id,producto_id,version) values (?,?,1)", version, producto);
        jdbc.update("insert into operaciones_producto (id,version_id,nombre,secuencia) values (?,?,'Envasar',1)", operacion, version);
        jdbc.update("insert into recursos_compatibles (id,operacion_id,maquina_id) values (?,?,?),(?,?,?)",
                UUID.randomUUID(), operacion, maquina, UUID.randomUUID(), operacion, maquinaDestino);
        jdbc.update("insert into turnos (id,nombre) values (?,'Turno HU27')", turno);
        jdbc.update("""
                insert into ordenes_produccion
                  (id,codigo,version_id,area_id,linea_id,turno_id,cantidad_objetivo,estado,inicio_programado,fin_programado)
                values (?,'OP-HU27',?,?,?,?,100,'EN_PRODUCCION',?,?)
                """, orden, version, area, linea, turno, Timestamp.from(inicio.minusSeconds(7200)),
                Timestamp.from(inicio.plusSeconds(1800)));
        jdbc.update("insert into operaciones_orden (id,orden_id,operacion_producto_id,secuencia) values (?,?,?,1)",
                operacionOrden, orden, operacion);
        jdbc.update("update ordenes_produccion set operacion_consolidacion_id=? where id=?", operacionOrden, orden);
        reporte(1, 40, 10);
        jdbc.update("insert into paradas (id,maquina_id,linea_id,orden_id,inicio,descripcion) values (?,?,?,?,?,'Interrupción de prueba')",
                parada, maquina, linea, orden, Timestamp.from(inicio.minusSeconds(5400)));
        var articulo = UUID.randomUUID();
        jdbc.update("insert into articulos (id,nombre,unidad) values (?,'Insumo HU27','kg')", articulo);
        jdbc.update("insert into materiales_requeridos (id,operacion_id,articulo_id,cantidad_por_unidad) values (?,?,?,2)",
                UUID.randomUUID(), operacion, articulo);
        jdbc.update("insert into reservas_materiales (id,orden_id,articulo_id,cantidad,estado) values (?,?,?,5,'PENDIENTE')",
                reserva, orden, articulo);
        jdbc.update("insert into controles_calidad (id,version_id,nombre,obligatorio) values (?,?,'Peso',true)",
                UUID.randomUUID(), version);
    }

    @Test
    void calculaDosEscenariosYPersisteLaFotografiaSinAlterarOperaciones() throws Exception {
        String estadoAntes = fila("ordenes_produccion", orden);
        String reservaAntes = fila("reservas_materiales", reserva);
        String paradaAntes = fila("paradas", parada);

        mvc.perform(get(BASE + "/contexto").with(user("hu27-supervisor"))
                        .param("ordenId", orden.toString()).param("paradaId", parada.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cantidadPendiente").value(60))
                .andExpect(jsonPath("$.maquinaAfectada").value("Equipo original"));
        var respuesta = comparar(jsonSolicitud(destino), "hu27-supervisor")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contexto.revisionAvance").value(1))
                .andExpect(jsonPath("$.alternativas.length()").value(2))
                .andExpect(jsonPath("$.alternativas[0].cantidadPendiente").value(60))
                .andExpect(jsonPath("$.alternativas[0].supuestos").value("Reinicio supuesto"))
                .andExpect(jsonPath("$.alternativas[0].evaluadaEn").isNotEmpty())
                .andExpect(jsonPath("$.alternativas[0].finalizacionEstimada").value(inicio.plusSeconds(7200).toString()))
                .andExpect(jsonPath("$.alternativas[0].retrasoSegundos").value(5400))
                .andExpect(jsonPath("$.alternativas[0].datosNoVerificables.REPARACION").isNotEmpty())
                .andExpect(jsonPath("$.alternativas[1].finalizacionEstimada").value(inicio.plusSeconds(3600).toString()))
                .andExpect(jsonPath("$.alternativas[1].recursosRequeridos.materiales[0].cantidadRequerida").value(120))
                .andExpect(jsonPath("$.alternativas[1].recursosRequeridos.saldoMateriales").value("NO_VERIFICADO"))
                .andExpect(jsonPath("$.alternativas[1].recursosRequeridos.controlesCalidadObligatorios.length()").value(1))
                .andReturn().getResponse();
        var id = json.readTree(respuesta.getContentAsByteArray()).path("id").asText();
        assertThat(respuesta.getHeader("Location")).endsWith("/" + id + "/comparacion");
        assertThat(fila("ordenes_produccion", orden)).isEqualTo(estadoAntes);
        assertThat(fila("reservas_materiales", reserva)).isEqualTo(reservaAntes);
        assertThat(fila("paradas", parada)).isEqualTo(paradaAntes);

        reporte(2, 80, 10);
        mvc.perform(get(BASE + "/{id}/comparacion", id).with(user("hu27-supervisor")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.contexto.cantidadPendiente").value(60))
                .andExpect(jsonPath("$.alternativas[0].nombre").value("Esperar"));
        mvc.perform(get(BASE + "/{id}/comparacion", id).with(user("hu27-ajeno")))
                .andExpect(status().isNotFound());
    }

    @Test
    void marcaRestriccionesYNoInventaLaFechaCuandoFaltaElAcumulado() throws Exception {
        jdbc.update("insert into paradas (id,maquina_id,inicio) values (?,?,?)",
                UUID.randomUUID(), maquinaDestino, Timestamp.from(inicio.minusSeconds(5)));
        jdbc.update("insert into suspensiones_actividad (id,area_id,linea_id,inicio) values (?,?,?,?)",
                UUID.randomUUID(), area, destino, Timestamp.from(inicio.minusSeconds(1)));
        jdbc.update("""
                insert into ordenes_produccion (id,area_id,linea_id,estado,inicio_programado,fin_programado)
                values (?,?,?,'PROGRAMADA',?,?)
                """, UUID.randomUUID(), area, destino, Timestamp.from(inicio), Timestamp.from(inicio.plusSeconds(900)));
        comparar(jsonSolicitud(destino), "hu27-supervisor").andExpect(status().isCreated())
                .andExpect(jsonPath("$.alternativas[1].restricciones.MAQUINAS").isNotEmpty())
                .andExpect(jsonPath("$.alternativas[1].restricciones.SEGURIDAD").isNotEmpty())
                .andExpect(jsonPath("$.alternativas[1].restricciones.PROGRAMACION").isNotEmpty())
                .andExpect(jsonPath("$.alternativas[0].restricciones.SEGURIDAD").doesNotExist());
        jdbc.update("delete from reportes_avance_orden where orden_id=?", orden);
        comparar(jsonSolicitud(destino), "hu27-supervisor").andExpect(status().isCreated())
                .andExpect(jsonPath("$.alternativas[0].cantidadPendiente").doesNotExist())
                .andExpect(jsonPath("$.alternativas[0].finalizacionEstimada").doesNotExist())
                .andExpect(jsonPath("$.alternativas[0].datosNoVerificables.AVANCE").isNotEmpty());
    }

    @Test
    void excluyeAreaAjenaYRevierteUnaComparacionIncompleta() throws Exception {
        comparar(jsonSolicitud(destino), "hu27-operador").andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/comparaciones").with(user("hu27-supervisor"))
                        .contentType(MediaType.APPLICATION_JSON).content(jsonSolicitud(destino)))
                .andExpect(status().isForbidden());
        comparar(jsonSolicitud(destinoAjeno), "hu27-supervisor").andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from evaluaciones_interrupcion where orden_id=?", Integer.class, orden))
                .isZero();
        comparar(jsonSolicitud(destino).replace("\"Trasladar\"", "\"Esperar\""), "hu27-supervisor")
                .andExpect(status().isBadRequest());
    }

    @Test
    void conservaLaSuspensionDeLaOperacionAlTrasladarlaHastaQueSeReanuda() throws Exception {
        cuenta(UUID.randomUUID(), area, "hu27-seguridad", "SEGURIDAD_INDUSTRIAL");
        var reporte = UUID.randomUUID();
        jdbc.update("""
                insert into reportes_seguridad (id,area_id,descripcion,estado,autor_id,reportado_en)
                values (?,?,'Suspensión HU27','REPORTADO',?,current_timestamp)
                """, reporte, area, supervisor);
        var suspension = mvc.perform(post("/api/v1/reportes-seguridad/{id}/suspensiones", reporte)
                        .with(user("hu27-seguridad")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"operacionOrdenId":"%s","motivo":"Riesgo en la actividad"}
                                """.formatted(operacionOrden)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lineaId").value(linea.toString()))
                .andReturn().getResponse();
        var suspensionId = json.readTree(suspension.getContentAsByteArray()).path("id").asText();
        entidades.flush();

        comparar(jsonSolicitud(destino), "hu27-supervisor").andExpect(status().isCreated())
                .andExpect(jsonPath("$.alternativas[0].restricciones.SEGURIDAD").isNotEmpty())
                .andExpect(jsonPath("$.alternativas[1].restricciones.SEGURIDAD").isNotEmpty());

        mvc.perform(post("/api/v1/reportes-seguridad/{reporte}/suspensiones/{suspension}/reanudar",
                        reporte, suspensionId).with(user("hu27-seguridad")).with(csrf()))
                .andExpect(status().isOk());
        comparar(jsonSolicitud(destino), "hu27-supervisor").andExpect(status().isCreated())
                .andExpect(jsonPath("$.alternativas[0].restricciones.SEGURIDAD").doesNotExist())
                .andExpect(jsonPath("$.alternativas[1].restricciones.SEGURIDAD").doesNotExist());
    }

    @Test
    void mantieneLaFechaNominalYAdvierteSiFaltaElHorarioDeOtraOrdenActiva() throws Exception {
        var otraOrden = UUID.randomUUID();
        jdbc.update("insert into ordenes_produccion (id,area_id,linea_id,estado) values (?,?,?,'EN_PRODUCCION')",
                otraOrden, area, destino);
        comparar(jsonSolicitud(destino), "hu27-supervisor").andExpect(status().isCreated())
                .andExpect(jsonPath("$.alternativas[0].datosNoVerificables.PROGRAMACION").doesNotExist())
                .andExpect(jsonPath("$.alternativas[1].datosNoVerificables.PROGRAMACION").isNotEmpty())
                .andExpect(jsonPath("$.alternativas[1].restricciones.PROGRAMACION").doesNotExist())
                .andExpect(jsonPath("$.alternativas[1].finalizacionEstimada").value(inicio.plusSeconds(3600).toString()));

        jdbc.update("update ordenes_produccion set inicio_programado=? where id=?", Timestamp.from(inicio), otraOrden);
        jdbc.update("""
                insert into ordenes_produccion (id,area_id,linea_id,estado,inicio_programado,fin_programado)
                values (?,?,?,'PROGRAMADA',?,?)
                """, UUID.randomUUID(), area, destino, Timestamp.from(inicio), Timestamp.from(inicio.plusSeconds(600)));
        comparar(jsonSolicitud(destino), "hu27-supervisor").andExpect(status().isCreated())
                .andExpect(jsonPath("$.alternativas[1].datosNoVerificables.PROGRAMACION").isNotEmpty())
                .andExpect(jsonPath("$.alternativas[1].restricciones.PROGRAMACION").isNotEmpty());

        jdbc.update("update ordenes_produccion set estado='FINALIZADA' where id=?", otraOrden);
        comparar(jsonSolicitud(destino), "hu27-supervisor").andExpect(status().isCreated())
                .andExpect(jsonPath("$.alternativas[1].datosNoVerificables.PROGRAMACION").doesNotExist())
                .andExpect(jsonPath("$.alternativas[1].restricciones.PROGRAMACION").isNotEmpty());
    }

    private String fila(String tabla, UUID id) {
        return jdbc.queryForObject("select to_jsonb(t)::text from " + tabla + " t where id=?", String.class, id);
    }

    private void linea(UUID id, UUID areaId, String nombre, int capacidad) {
        jdbc.update("""
                insert into lineas (id,area_id,nombre,activo,capacidad,unidad_capacidad,periodo_capacidad)
                values (?,?,?,true,?,'unidades',interval '1 hour')
                """, id, areaId, nombre, capacidad);
    }

    private void cuenta(UUID id, UUID areaId, String login, String rol) {
        jdbc.update("insert into usuarios (id,referencia_autenticacion,areas_ids,activo) values (?,?,ARRAY[cast(? as uuid)],true)",
                id, login, areaId);
        jdbc.update("""
                insert into usuario_roles (id,usuario_id,rol_id,asignado_en)
                select ?,?,id,current_timestamp - interval '1 day' from roles where codigo=?
                """, UUID.randomUUID(), id, rol);
    }

    private void reporte(long revision, int aceptadas, int pendientes) {
        jdbc.update("""
                insert into reportes_avance_orden
                  (id,orden_id,operacion_orden_id,linea_id,turno_id,revision,clave_operacion,procesadas,
                   aceptadas,rechazadas,pendientes,resultado_final,descripcion,responsable_id,registrado_en)
                values (?,?,?,?,?,?,?,?,?,0,?,false,'Acumulado HU27',?,current_timestamp)
                """, UUID.randomUUID(), orden, operacionOrden, linea, turno, revision, UUID.randomUUID(),
                aceptadas + pendientes, aceptadas, pendientes, supervisor);
    }

    private String jsonSolicitud(UUID destinoId) {
        return """
                {"ordenId":"%s","paradaId":"%s","alternativas":[
                 {"nombre":"Esperar","tipo":"ESPERAR_REPARACION","disponibleDesde":"%s","supuestos":"Reinicio supuesto"},
                 {"nombre":"Trasladar","tipo":"TRASLADAR_PRODUCCION","lineaId":"%s","disponibleDesde":"%s","supuestos":"Traslado en una hora"}
                ]}
                """.formatted(orden, parada, inicio, destinoId, inicio);
    }

    private ResultActions comparar(String contenido, String usuario) throws Exception {
        return mvc.perform(post(BASE + "/comparaciones").with(user(usuario)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(contenido));
    }
}
