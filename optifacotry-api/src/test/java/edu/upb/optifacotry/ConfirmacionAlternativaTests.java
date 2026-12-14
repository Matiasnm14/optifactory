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
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
    @Autowired DataSource dataSource;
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
    private final UUID receta = UUID.randomUUID();
    private final UUID lote = UUID.randomUUID();
    private final UUID articulo = UUID.randomUUID();
    private final UUID operacion = UUID.randomUUID();
    private final String loginSupervisor = "hu39-supervisor-" + supervisor;
    private final String loginEditor = "hu39-editor-receta-" + supervisor;
    private final String loginInventario = "hu39-inventario-" + supervisor;
    private final String loginOperador = "hu39-operador-" + supervisor;
    private final String loginAjeno = "hu39-ajeno-" + supervisor;
    private final Instant inicio = Instant.now().truncatedTo(ChronoUnit.DAYS).plus(2, ChronoUnit.DAYS).plusSeconds(54000);

    @BeforeEach
    void preparar() {
        UUID ajena = UUID.randomUUID();
        jdbc.update("insert into areas (id,nombre,activo) values (?,'Propia HU39',true),(?,'Ajena HU39',true)", area, ajena);
        cuenta(supervisor, area, loginSupervisor, "SUPERVISION_PRODUCCION");
        cuenta(UUID.randomUUID(), ajena, loginAjeno, "SUPERVISION_PRODUCCION");
        cuenta(UUID.randomUUID(), area, loginOperador, "OPERACION");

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

        UUID almacen = UUID.randomUUID();
        jdbc.update("insert into articulos (id,nombre,unidad,activo,requiere_lote) values (?,'Material HU39','kg',true,false)", articulo);
        jdbc.update("insert into almacenes (id,nombre,activo) values (?,'Almacén HU39',true)", almacen);
        jdbc.update("insert into materiales_requeridos (id,operacion_id,articulo_id,cantidad_por_unidad) values (?,?,?,2)",
                receta, operacion, articulo);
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
        assertThat(leer(mvc.perform(get(BASE + "/{id}/aplicacion", id).with(user(loginSupervisor)))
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
        mvc.perform(get(BASE + "/{id}/aplicacion/previsualizacion", id).with(user(loginAjeno)))
                .andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/{id}/aplicacion/previsualizacion", id).with(user(loginOperador)))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/{id}/aplicacion", id).with(user(loginSupervisor))
                        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rechazaUnTrasladoSiSeRetiraLaDisponibilidadDuranteLaConfirmacion() throws Exception {
        UUID persona = UUID.randomUUID();
        UUID disponibilidad = UUID.randomUUID();
        jdbc.update("update lineas set dotacion_minima=1 where id=?", destino);
        jdbc.update("insert into personas (id,area_id,nombre,activo) values (?,?,'Operario HU39',true)", persona, area);
        jdbc.update("""
                insert into periodos_personal (id,persona_id,tipo,inicio,fin) values (?,?,'DISPONIBILIDAD',?,?)
                """, disponibilidad, persona, Timestamp.from(inicio.minusSeconds(60)), Timestamp.from(inicio.plusSeconds(3600)));

        verificarCambioConcurrente("datosNoVerificables.PERSONAL", conexion -> {
            try (var quitar = conexion.prepareStatement("delete from periodos_personal where id=?")) {
                quitar.setObject(1, disponibilidad);
                assertThat(quitar.executeUpdate()).isEqualTo(1);
            }
        });
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rechazaUnTrasladoSiSeRegistraUnaParadaDuranteLaConfirmacion() throws Exception {
        verificarCambioConcurrente("restricciones.MAQUINAS", this::insertarParada);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void dejaPendienteElTrasladoMientrasSigueAbiertaUnaEscrituraDeParada() throws Exception {
        String id = comparar(true);
        String firma = leer(vista(id).andExpect(status().isOk())).path("confirmacion").asText();
        assertThat(firma).hasSize(64);
        try (var conexion = dataSource.getConnection()) {
            conexion.setAutoCommit(false);
            try {
                insertarParada(conexion);
                aplicar(id, firma).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Se están actualizando los recursos")));
            } finally {
                conexion.rollback();
            }
        }
        comprobarOrdenSinTraslado();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void dejaPendienteElTrasladoSiLaRecetaCambiaYLaReservaYaNoAlcanza() throws Exception {
        cuenta(UUID.randomUUID(), area, loginEditor, "SUPERVISION_PRODUCCION");
        verificarCambioConcurrente("restricciones.MATERIAL_" + articulo, conexion ->
                cambiarReceta().andExpect(status().isOk()).andExpect(jsonPath("$.cantidadPorUnidad").value(3)));

        comprobarCoberturaPendiente(180, 120);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void laEdicionDeRecetaEsperaHastaQueTerminaUnaConfirmacionYaVerificada() throws Exception {
        cuenta(UUID.randomUUID(), area, loginEditor, "SUPERVISION_PRODUCCION");
        verificarQueLaEdicionEspera("update materiales_requeridos", () ->
                cambiarReceta().andExpect(status().isOk()).andExpect(jsonPath("$.cantidadPorUnidad").value(3)));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void dejaPendienteElTrasladoSiElLoteDeLaReservaVenceAntesDelFinProgramado() throws Exception {
        prepararLoteDeReserva();
        verificarCambioConcurrente("restricciones.MATERIAL_" + articulo, conexion -> acortarVencimiento());
        comprobarCoberturaPendiente(120, 0);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void laEdicionDelVencimientoEsperaHastaQueTerminaUnaConfirmacionYaVerificada() throws Exception {
        prepararLoteDeReserva();
        verificarQueLaEdicionEspera("update lotes", this::acortarVencimiento);
    }

    @Test
    void bloqueaUnaSuspensionHistoricaSinResponsableDeReanudacion() throws Exception {
        String id = comparar(true);
        String firma = leer(vista(id).andExpect(status().isOk())).path("confirmacion").asText();
        assertThat(firma).hasSize(64);
        UUID suspension = UUID.randomUUID();
        jdbc.update("""
                insert into suspensiones_actividad (id,area_id,linea_id,inicio,motivo,reanudado_en)
                values (?,?,?,now() - interval '1 day','Suspensión de seguridad',now())
                """, suspension, area, destino);

        aplicar(id, firma).andExpect(status().isConflict())
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.restricciones.SEGURIDAD").isNotEmpty());
        comprobarOrdenSinTraslado();

        jdbc.update("update suspensiones_actividad set reanudado_por=? where id=?", supervisor, suspension);
        assertThat(leer(vista(id).andExpect(status().isOk())).path("confirmacion").asText()).hasSize(64);
    }

    @Test
    void admiteUnLoteVigenteHastaElFinExclusivoAMedianoche() throws Exception {
        prepararLoteDeReserva();
        jdbc.update("""
                update turnos set inicio='20:00', fin='04:00'
                where id=(select turno_id from ordenes_produccion where id=?)
                """, orden);
        var medianoche = fechaProgramada().plusDays(1).atStartOfDay(ZoneId.of("America/La_Paz")).toInstant();
        // El pendiente de 60 unidades a 100 unidades por hora dura 36 minutos.
        var inicioNocturno = medianoche.minusSeconds(2160);
        String id = comparar(true);
        var ruta = BASE + "/{id}/aplicacion/previsualizacion";

        mvc.perform(get(ruta, id).with(user(loginSupervisor))
                        .param("inicioSolicitado", inicioNocturno.plusSeconds(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.materiales[0].cubierta").value(0))
                .andExpect(jsonPath("$.confirmacion").isEmpty());

        String firma = leer(mvc.perform(get(ruta, id).with(user(loginSupervisor))
                        .param("inicioSolicitado", inicioNocturno.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.propuesta.fin").value(medianoche.toString()))
                .andExpect(jsonPath("$.materiales[0].cubierta").value(120))).path("confirmacion").asText();
        assertThat(firma).hasSize(64);
        var datos = json.createObjectNode().put("confirmacion", firma).put("inicioSolicitado", inicioNocturno.toString());
        mvc.perform(post(BASE + "/{id}/aplicacion", id).with(user(loginSupervisor)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(datos.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("APLICADA"));
    }

    @Test
    void impideTrasladarMientrasElRetornoSigaVencidoDespuesDeCerrarLaParada() throws Exception {
        var tecnico = "hu39-tecnico-" + supervisor;
        var responsable = "hu39-responsable-" + supervisor;
        UUID responsableId = UUID.randomUUID();
        cuenta(UUID.randomUUID(), area, tecnico, "MANTENIMIENTO");
        cuenta(responsableId, area, responsable, "RESPONSABLE_MANTENIMIENTO");
        UUID intervencion = UUID.randomUUID();
        jdbc.update("""
                insert into intervenciones (id,maquina_id,estado,verificacion,resultado)
                values (?,?,'COMPLETADA','Revisada','Reparada')
                """, intervencion, maquinaDestino);
        jdbc.update("""
                insert into trabajos_intervencion
                    (id,intervencion_id,clave_operacion,diagnostico,actividades,responsable_id,registrado_en)
                values (?,?,?,'Falla','Reparación',?,now())
                """, UUID.randomUUID(), intervencion, UUID.randomUUID(), responsableId);

        aprobarRetorno(intervencion, tecnico, responsable);
        comprobarDisponibilidadRetorno("DISPONIBLE", "RETORNO_APROBADO");
        String id = comparar(true);
        String firma = leer(vista(id).andExpect(status().isOk())).path("confirmacion").asText();
        assertThat(firma).hasSize(64);

        var datos = json.createObjectNode().put("maquinaId", maquinaDestino.toString())
                .put("lineaId", destino.toString()).put("inicio", Instant.now().toString())
                .put("descripcion", "Parada posterior a la autorización de retorno");
        String paradaPosterior = leer(mvc.perform(post("/api/v1/paradas").with(user(loginSupervisor)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(datos.toString()))
                .andExpect(status().isCreated())).path("id").asText();
        var cierre = json.createObjectNode().put("fin", Instant.now().toString());
        mvc.perform(post("/api/v1/paradas/{id}/reanudacion", paradaPosterior).with(user(loginSupervisor)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(cierre.toString()))
                .andExpect(status().isOk());

        comprobarDisponibilidadRetorno("NO_DISPONIBLE", "PARADA");
        aplicar(id, firma).andExpect(status().isConflict())
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.restricciones.RETORNO_MAQUINAS").isNotEmpty());
        comprobarOrdenSinTraslado();
        vista(id).andExpect(status().isOk()).andExpect(jsonPath("$.confirmacion").isEmpty())
                .andExpect(jsonPath("$.restricciones.RETORNO_MAQUINAS").isNotEmpty());

        aprobarRetorno(intervencion, tecnico, responsable);
        comprobarDisponibilidadRetorno("DISPONIBLE", "RETORNO_APROBADO");
        String nuevaFirma = leer(vista(id).andExpect(status().isOk())).path("confirmacion").asText();
        assertThat(nuevaFirma).hasSize(64);
        aplicar(id, nuevaFirma).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("APLICADA"));
    }

    private void aprobarRetorno(UUID intervencion, String tecnico, String responsable) throws Exception {
        String ruta = "/api/v1/retornos-servicio/evaluaciones";
        String datos = """
                {"maquinaId":"%s","intervencionId":"%s","sinCondicionesPendientes":true,
                 "verificaciones":[{"descripcion":"Prueba funcional","resultado":"CONFORME"}]}
                """.formatted(maquinaDestino, intervencion);
        String evaluacion = leer(mvc.perform(post(ruta).with(user(tecnico)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(datos)).andExpect(status().isCreated()))
                .path("id").asText();
        mvc.perform(post(ruta + "/{id}/decision", evaluacion).with(user(responsable)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APROBADA\",\"restriccionesRevisadas\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("APROBADA"));
    }

    private void comprobarDisponibilidadRetorno(String estado, String motivo) throws Exception {
        var resultado = leer(mvc.perform(get("/api/v1/maquinas/disponibilidad-retorno").with(user(loginSupervisor)))
                .andExpect(status().isOk()));
        for (var equipo : resultado.path("content")) {
            if (maquinaDestino.toString().equals(equipo.path("maquinaId").asText())) {
                assertThat(equipo.path("estado").asText()).isEqualTo(estado);
                assertThat(equipo.path("motivo").asText()).isEqualTo(motivo);
                return;
            }
        }
        throw new AssertionError("La máquina de destino no aparece en la disponibilidad de retorno");
    }

    private void prepararLoteDeReserva() {
        cuenta(UUID.randomUUID(), area, loginInventario, "INVENTARIO");
        jdbc.update("update articulos set requiere_lote=true where id=?", articulo);
        jdbc.update("insert into lotes (id,articulo_id,codigo,vencimiento,area_id) values (?,?,?,?,?)",
                lote, articulo, "HU39-" + lote, fechaProgramada(), area);
        jdbc.update("update movimientos_inventario set lote_id=? where articulo_id=?", lote, articulo);
        jdbc.update("update reservas_materiales set lote_id=? where id=?", lote, reserva);
    }

    private LocalDate fechaProgramada() {
        return inicio.atOffset(ZoneOffset.UTC).toLocalDate();
    }

    private void acortarVencimiento() throws Exception {
        String vencimiento = fechaProgramada().minusDays(1).toString();
        var datos = json.createObjectNode().put("articuloId", articulo.toString())
                .put("areaId", area.toString()).put("codigo", "HU39-" + lote).put("vencimiento", vencimiento);
        mvc.perform(put("/api/v1/lotes/{id}", lote).with(user(loginInventario)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(datos.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.vencimiento").value(vencimiento));
    }

    private void comprobarCoberturaPendiente(int requerida, int cubierta) {
        assertThat(jdbc.queryForObject("""
                select (a.nueva_verificacion #>> '{materiales,0,requerida}')::numeric = ?
                   and (a.nueva_verificacion #>> '{materiales,0,cubierta}')::numeric = ?
                from aplicaciones_alternativa a
                join evaluaciones_interrupcion e on e.id=a.evaluacion_id
                where e.orden_id=? and a.estado='PENDIENTE'
                """, Boolean.class, requerida, cubierta, orden)).isTrue();
    }

    private void verificarQueLaEdicionEspera(String consulta, RunnableConExcepcion cambiar) throws Exception {
        String id = comparar(true);
        String firma = leer(vista(id).andExpect(status().isOk())
                .andExpect(jsonPath("$.materiales[0].requerida").value(120))
                .andExpect(jsonPath("$.materiales[0].cubierta").value(120))).path("confirmacion").asText();
        assertThat(firma).hasSize(64);

        try (var ejecutor = Executors.newFixedThreadPool(2); var conexion = dataSource.getConnection()) {
            conexion.setAutoCommit(false);
            try (var barrera = conexion.createStatement()) {
                barrera.execute("lock table eventos_orden in share mode");
                int bloqueador;
                try (var filas = barrera.executeQuery("select pg_backend_pid()")) {
                    assertThat(filas.next()).isTrue();
                    bloqueador = filas.getInt(1);
                }
                var aplicacion = ejecutor.submit(() -> aplicar(id, firma));
                int confirmacion = esperarBloqueoPostgresql(bloqueador, "insert into eventos_orden");
                var edicion = ejecutor.submit(() -> {
                    cambiar.ejecutar();
                    return null;
                });
                esperarBloqueoPostgresql(confirmacion, consulta);
                conexion.commit();

                aplicacion.get(20, TimeUnit.SECONDS).andExpect(status().isOk())
                        .andExpect(jsonPath("$.estado").value("APLICADA"));
                edicion.get(20, TimeUnit.SECONDS);
            } finally {
                conexion.rollback();
            }
        }
        assertThat(jdbc.queryForObject("select linea_id from ordenes_produccion where id=?", UUID.class, orden))
                .isEqualTo(destino);
    }

    private ResultActions cambiarReceta() throws Exception {
        var datos = json.createObjectNode().put("operacionId", operacion.toString())
                .put("articuloId", articulo.toString()).put("cantidadPorUnidad", 3);
        return mvc.perform(put("/api/v1/materiales-requeridos/{id}", receta).with(user(loginEditor)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(datos.toString()));
    }

    private void insertarParada(Connection conexion) throws Exception {
        try (var alta = conexion.prepareStatement("""
                insert into paradas (id,maquina_id,inicio,descripcion)
                values (?,?,now(),'Parada concurrente HU39')
                """)) {
            alta.setObject(1, UUID.randomUUID());
            alta.setObject(2, maquinaDestino);
            assertThat(alta.executeUpdate()).isEqualTo(1);
        }
    }

    private void verificarCambioConcurrente(String condicion, CambioConcurrente cambio) throws Exception {
        String id = comparar(true);
        String firma = leer(vista(id).andExpect(status().isOk())).path("confirmacion").asText();
        assertThat(firma).hasSize(64);
        try (var ejecutor = Executors.newSingleThreadExecutor(); var conexion = dataSource.getConnection()) {
            conexion.setAutoCommit(false);
            try {
                int bloqueador;
                try (var bloqueo = conexion.prepareStatement("select pg_backend_pid() from usuarios where id=? for update")) {
                    bloqueo.setObject(1, supervisor);
                    try (var filas = bloqueo.executeQuery()) {
                        assertThat(filas.next()).isTrue();
                        bloqueador = filas.getInt(1);
                    }
                }
                var respuesta = ejecutor.submit(() -> aplicar(id, firma));
                esperarBloqueoPostgresql(bloqueador, "usuarios");
                cambio.ejecutar(conexion);
                conexion.commit();
                respuesta.get(20, TimeUnit.SECONDS).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                        .andExpect(jsonPath("$." + condicion).isNotEmpty())
                        .andExpect(jsonPath("$.cambios[0].estado").value("PENDIENTE"))
                        .andExpect(jsonPath("$.cambios[1].estado").value("PENDIENTE"));
            } finally {
                conexion.rollback();
            }
        }
        comprobarOrdenSinTraslado();
    }

    private void comprobarOrdenSinTraslado() {
        assertThat(jdbc.queryForObject("select linea_id from ordenes_produccion where id=?", UUID.class, orden)).isEqualTo(linea);
        assertThat(jdbc.queryForObject("select inicio_programado from ordenes_produccion where id=?", Timestamp.class, orden))
                .isEqualTo(Timestamp.from(inicio.minusSeconds(7200)));
        assertThat(jdbc.queryForObject("select fin_programado from ordenes_produccion where id=?", Timestamp.class, orden))
                .isEqualTo(Timestamp.from(inicio.plusSeconds(1800)));
        assertThat(jdbc.queryForObject("select count(*) from eventos_orden where orden_id=?", Long.class, orden)).isZero();
    }

    private int esperarBloqueoPostgresql(int bloqueador, String consulta) throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        do {
            var procesos = jdbc.queryForList("""
                    select pid from pg_stat_activity where ? = any(pg_blocking_pids(pid)) and query ilike ?
                    """, Integer.class, bloqueador, "%" + consulta + "%");
            if (!procesos.isEmpty()) return procesos.getFirst();
            Thread.sleep(30);
        } while (System.nanoTime() < limite);
        throw new AssertionError("No se detectó el bloqueo esperado: " + consulta);
    }

    @FunctionalInterface
    private interface RunnableConExcepcion {
        void ejecutar() throws Exception;
    }

    @FunctionalInterface
    private interface CambioConcurrente {
        void ejecutar(Connection conexion) throws Exception;
    }

    private String comparar(boolean aprobar) throws Exception {
        String solicitud = """
                {"ordenId":"%s","paradaId":"%s","alternativas":[
                   {"nombre":"Esperar","tipo":"ESPERAR_REPARACION","supuestos":"Reparación"},
                   {"nombre":"Trasladar","tipo":"TRASLADAR_PRODUCCION","lineaId":"%s","disponibleDesde":"%s","supuestos":"Traslado"}
                ]}
                """.formatted(orden, parada, destino, inicio);
        var comparacion = leer(mvc.perform(post(BASE + "/comparaciones").with(user(loginSupervisor)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(solicitud)).andExpect(status().isCreated()));
        String id = comparacion.path("id").asText();
        if (aprobar) {
            var datos = json.createObjectNode().put("alternativaId", comparacion.path("alternativas").get(1).path("id").asText())
                    .put("justificacion", "Trasladar a la línea disponible");
            mvc.perform(post(BASE + "/{id}/decision", id).with(user(loginSupervisor)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(datos.toString())).andExpect(status().isOk());
        }
        if (TestTransaction.isActive()) {
            entidades.flush();
            entidades.clear();
        }
        return id;
    }

    private ResultActions vista(String id) throws Exception {
        return mvc.perform(get(BASE + "/{id}/aplicacion/previsualizacion", id).with(user(loginSupervisor)));
    }

    private ResultActions aplicar(String id, String firma) throws Exception {
        return mvc.perform(post(BASE + "/{id}/aplicacion", id).with(user(loginSupervisor)).with(csrf())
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
