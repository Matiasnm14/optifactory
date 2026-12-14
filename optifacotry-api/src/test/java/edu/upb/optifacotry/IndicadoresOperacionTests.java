package edu.upb.optifacotry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.StreamSupport;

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
class IndicadoresOperacionTests {
    private static final String RUTA = "/api/v1/indicadores-operacion";
    private static final String DESDE = "2025-04-01T10:00:00Z";
    private static final String HASTA = "2025-04-01T11:00:00Z";
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        TestPostgres.configure(registry, "OPTIFACTORY_INDICADORES_TEST_DB_URL", POSTGRES);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;

    private UUID area;
    private UUID linea;
    private UUID turno;
    private UUID supervisor;

    @BeforeEach
    void preparar() {
        area = area();
        linea = linea(area);
        turno = UUID.randomUUID();
        jdbc.update("INSERT INTO turnos (id, nombre) VALUES (?, 'Turno HU26')", turno);
        supervisor = cuenta(area, "SUPERVISION_PRODUCCION");
    }

    @Test
    void atribuyeLaOrdenAlUltimoPlanAlCorteYRespetaElFinExclusivo() throws Exception {
        UUID destino = linea(area);
        var producto = producto("ud");
        UUID trasladada = orden(area, destino, producto, 100, "EN_PRODUCCION");
        programar(trasladada, linea, 9, 10, 20, "PROGRAMACION_CONFIRMADA");
        programar(trasladada, destino, 40, 10, 50, "ORDEN_REPROGRAMADA");
        reporte(trasladada, destino, 1, 110, true, "2025-04-01T10:25:00Z");

        var otra = producto("kg");
        UUID salidaPeriodo = orden(area, linea, otra, 5, "EN_PRODUCCION");
        programar(salidaPeriodo, linea, 4, 10, 18, "PROGRAMACION_CONFIRMADA");
        programar(salidaPeriodo, linea, 42, 12, 0, "ORDEN_REPROGRAMADA");
        reporte(salidaPeriodo, linea, 1, 5, true, "2025-04-01T10:24:00Z");
        UUID borde = orden(area, linea, otra, 7, "EN_PRODUCCION");
        programar(borde, linea, 6, 11, 0, "PROGRAMACION_CONFIRMADA");
        reporte(borde, linea, 1, 7, true, "2025-04-01T10:20:00Z");

        var antes = consultar(linea, DESDE, "2025-04-01T10:30:00Z", supervisor);
        var origen = porId(antes.path("produccion"), "productoId", producto.id());
        assertThat(origen.path("planificada").path("valor").asInt()).isEqualTo(100);
        assertThat(origen.path("real").path("valor").asInt()).isEqualTo(110);
        assertThat(origen.path("cumplimiento").path("valor").asInt()).isEqualTo(110);
        assertThat(origen.path("conteos").path("reportesConLineaDistinta").asInt()).isEqualTo(1);
        assertThat(porId(antes.path("produccion"), "productoId", otra.id()).path("real").path("valor").asInt()).isEqualTo(5);
        assertThat(consultar(linea, DESDE, HASTA, supervisor).path("produccion").get(0)
                .path("planificada").path("cobertura").asText()).isEqualTo("SIN_DATOS");
        assertThat(porId(consultar(destino, DESDE, HASTA, supervisor).path("produccion"), "productoId", producto.id())
                .path("real").path("valor").asInt()).isEqualTo(110);
        var siguiente = consultar(linea, HASTA, "2025-04-01T12:00:00Z", supervisor).path("produccion");
        assertThat(porId(siguiente, "productoId", otra.id()).path("planificada").path("valor").asInt()).isEqualTo(7);
    }

    @Test
    void usaLaRevisionFinalYLasCorreccionesDelMismoReporteAnterioresAlCorte() throws Exception {
        var producto = producto("ud");
        UUID orden = orden(area, linea, producto, 100, "FINALIZADA");
        programar(orden, linea, 4, 10, 18, "PROGRAMACION_CONFIRMADA");
        UUID parcial = reporte(orden, linea, 1, 40, false, "2025-04-01T10:20:00Z");
        correccion(parcial, 37, "2025-04-01T10:25:00Z");
        UUID fin = reporte(orden, linea, 2, 100, true, "2025-04-01T10:40:00Z");
        correccion(fin, 96, "2025-04-01T10:50:00Z");

        var primero = consultar(linea, DESDE, "2025-04-01T10:30:00Z", supervisor).path("produccion").get(0);
        assertThat(primero.path("planificada").path("valor").asInt()).isEqualTo(100);
        assertThat(primero.path("real").path("valor").isNull()).isTrue();
        assertThat(primero.path("real").path("motivos").toString()).contains("REPORTE_PARCIAL");
        var confirmado = consultar(linea, DESDE, "2025-04-01T10:50:00Z", supervisor).path("produccion").get(0);
        assertThat(confirmado.path("real").path("valor").asInt()).isEqualTo(100);
        var corregido = consultar(linea, DESDE, HASTA, supervisor).path("produccion").get(0);
        assertThat(corregido.path("real").path("valor").asInt()).isEqualTo(96);
        assertThat(corregido.path("cumplimiento").path("valor").asInt()).isEqualTo(96);
        assertThat(corregido.path("conteos").path("reporteFinal").asInt()).isEqualTo(1);
    }

    @Test
    void distingueCeroDeAusenciaYSeparaProductosYUnidades() throws Exception {
        var unidades = producto("ud");
        var peso = producto("kg");
        UUID observado = orden(area, linea, unidades, 100, "FINALIZADA");
        UUID parcial = orden(area, linea, unidades, 50, "EN_PRODUCCION");
        UUID sinReporte = orden(area, linea, unidades, 30, "PROGRAMADA");
        UUID metaCero = orden(area, linea, peso, 0, "FINALIZADA");
        UUID legado = orden(area, linea, unidades, 40, "PROGRAMADA");
        jdbc.update("UPDATE ordenes_produccion SET fin_programado = cast(? AS timestamptz) WHERE id = ?",
                "2025-04-01T10:20:00Z", legado);
        for (UUID id : new UUID[]{observado, parcial, sinReporte, metaCero}) {
            programar(id, linea, 4, 10, 15, "PROGRAMACION_CONFIRMADA");
        }
        reporte(observado, linea, 1, 0, true, "2025-04-01T10:20:00Z");
        reporte(parcial, linea, 1, 25, false, "2025-04-01T10:20:00Z");
        reporte(metaCero, linea, 1, 0, true, "2025-04-01T10:20:00Z");

        var grupos = consultar(linea, DESDE, HASTA, supervisor).path("produccion");
        var ud = porId(grupos, "productoId", unidades.id());
        assertThat(ud.path("unidad").asText()).isEqualTo("ud");
        assertThat(ud.path("planificada").path("valor").asInt()).isEqualTo(150);
        assertThat(ud.path("planificada").path("motivos").toString())
                .contains("OBJETIVO_HISTORICO_NO_VERIFICADO", "PROGRAMACION_HISTORICA_NO_VERIFICADA");
        assertThat(ud.path("real").path("valor").asInt()).isZero();
        assertThat(ud.path("real").path("cobertura").asText()).isEqualTo("PARCIAL");
        assertThat(ud.path("conteos").path("reporteAusente").asInt()).isEqualTo(2);
        assertThat(ud.path("cumplimiento").path("valor").isNull()).isTrue();
        var kg = porId(grupos, "productoId", peso.id());
        assertThat(kg.path("unidad").asText()).isEqualTo("kg");
        assertThat(kg.path("planificada").path("valor").asInt()).isZero();
        assertThat(kg.path("real").path("cobertura").asText()).isEqualTo("COMPLETA");
        assertThat(kg.path("cumplimiento").path("motivos").toString()).contains("PLAN_CERO");
    }

    @Test
    void conservaLaParadaEnSuLineaTrasUnaReprogramacionPosteriorAlCorte() throws Exception {
        UUID destino = linea(area), maquina = UUID.randomUUID(), causa = causa("Parada histórica");
        UUID orden = orden(area, linea, producto("ud"), 100, "PROGRAMADA");
        programar(orden, linea, 4, 10, 30, "PROGRAMACION_CONFIRMADA");
        jdbc.update("INSERT INTO maquinas (id, linea_id) VALUES (?, ?)", maquina, linea);
        UUID parada = parada(linea, maquina, causa, "2025-04-01T10:05:00Z", "2025-04-01T10:20:00Z");
        jdbc.update("UPDATE paradas SET orden_id = ? WHERE id = ?", orden, parada);

        var original = consultar(linea, DESDE, HASTA, supervisor).path("paradas");
        assertThat(original.path("total").path("valor").asInt()).isEqualTo(900);
        assertThat(original.path("total").path("cobertura").asText()).isEqualTo("COMPLETA");
        var destinoOriginal = consultar(destino, DESDE, HASTA, supervisor).path("paradas");
        assertThat(destinoOriginal.path("conteos").path("registros").asInt()).isZero();

        var detalle = json.createObjectNode();
        detalle.putObject("anterior").put("lineaId", linea.toString());
        detalle.putObject("nuevo").put("lineaId", destino.toString());
        jdbc.update("""
                INSERT INTO eventos_orden (id, orden_id, tipo, detalle, ocurrido_en)
                VALUES (?, ?, 'ORDEN_REPROGRAMADA', cast(? AS jsonb), cast(? AS timestamptz))
                """, UUID.randomUUID(), orden, detalle.toString(), "2025-04-01T12:00:00Z");
        jdbc.update("UPDATE ordenes_produccion SET linea_id = ? WHERE id = ?", destino, orden);

        assertThat(consultar(linea, DESDE, HASTA, supervisor).path("paradas")).isEqualTo(original);
        assertThat(consultar(destino, DESDE, HASTA, supervisor).path("paradas")).isEqualTo(destinoOriginal);

        jdbc.update("UPDATE maquinas SET linea_id = ? WHERE id = ?", destino, maquina);
        assertThat(consultar(linea, DESDE, HASTA, supervisor).path("paradas")).isEqualTo(original);
        assertThat(consultar(destino, DESDE, HASTA, supervisor).path("paradas")).isEqualTo(destinoOriginal);
    }

    @Test
    void conservaLaParadaCuandoLaMaquinaSeTrasladaPorApiAOtraArea() throws Exception {
        UUID otraArea = area(), destino = linea(otraArea), maquina = UUID.randomUUID();
        UUID responsable = cuenta(area, "RESPONSABLE_MANTENIMIENTO");
        jdbc.update("UPDATE usuarios SET areas_ids = ARRAY[cast(? AS uuid), cast(? AS uuid)] WHERE id = ?",
                area, otraArea, responsable);
        UUID supervisorDestino = cuenta(otraArea, "SUPERVISION_PRODUCCION");
        String codigo = "EQ-" + maquina;
        jdbc.update("INSERT INTO maquinas (id, codigo, linea_id, activo) VALUES (?, ?, ?, true)", maquina, codigo, linea);
        parada(linea, maquina, causa("Parada con traslado"), "2025-04-01T10:05:00Z", "2025-04-01T10:20:00Z");
        var origen = consultar(linea, DESDE, HASTA, supervisor).path("paradas");
        assertThat(origen.path("total").path("valor").asInt()).isEqualTo(900);
        assertThat(origen.path("total").path("cobertura").asText()).isEqualTo("COMPLETA");

        mvc.perform(put("/api/v1/maquinas/{id}", maquina).with(user(login(responsable))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"codigo":"%s","lineaId":"%s","activo":true}
                        """.formatted(codigo, destino)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lineaId").value(destino.toString()));

        assertThat(consultar(linea, DESDE, HASTA, supervisor).path("paradas")).isEqualTo(origen);
        assertThat(consultar(destino, DESDE, HASTA, supervisorDestino).path("paradas").path("conteos")
                .path("registros").asInt()).isZero();
    }

    @Test
    void rechazaLaLineaContradictoriaAlCrearOReasignarUnaParada() throws Exception {
        UUID destino = linea(area), maquina = UUID.randomUUID();
        jdbc.update("INSERT INTO maquinas (id, linea_id) VALUES (?, ?)", maquina, destino);
        var datos = json.createObjectNode().put("maquinaId", maquina.toString()).put("lineaId", linea.toString())
                .put("inicio", "2025-04-01T10:05:00Z").put("descripcion", "Parada HU26");
        String error = "La línea de la parada debe coincidir con la línea asignada a la máquina.";
        mvc.perform(post("/api/v1/paradas").with(user(login(supervisor))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(datos.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value(error));
        var creada = mvc.perform(post("/api/v1/paradas").with(user(login(supervisor))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(datos.deepCopy().put("lineaId", destino.toString()).toString()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = json.readTree(creada).path("id").asText();
        mvc.perform(put("/api/v1/paradas/{id}", id).with(user(login(supervisor))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(datos.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value(error));
        assertThat(consultar(linea, DESDE, HASTA, supervisor).path("paradas").path("conteos")
                .path("registros").asInt()).isZero();
    }

    @Test
    void conservaElObjetivoHistoricoConAvancePorOperacionYSinReporteGlobal() throws Exception {
        var producto = producto("kg");
        UUID orden = orden(area, linea, producto, 100, "EN_PRODUCCION");
        programar(orden, linea, 4, 10, 45, "PROGRAMACION_CONFIRMADA");
        jdbc.update("""
                INSERT INTO eventos_orden (id, orden_id, tipo, ocurrido_en)
                VALUES (?, ?, 'INICIAR', '2025-04-01T10:01:00Z')
                """, UUID.randomUUID(), orden);
        UUID operacion = UUID.randomUUID();
        jdbc.update("INSERT INTO operaciones_orden (id, orden_id) VALUES (?, ?)", operacion, orden);
        jdbc.update("""
                INSERT INTO registros_produccion (id, operacion_orden_id, linea_id, turno_id, total,
                    aceptadas, rechazadas, pendientes, registrado_en)
                VALUES (?, ?, ?, ?, 40, 40, 0, 0, '2025-04-01T10:50:00Z')
                """, UUID.randomUUID(), operacion, linea, turno);

        var alRegistrar = consultar(linea, DESDE, "2025-04-01T10:50:00Z", supervisor).path("produccion").get(0);
        assertThat(alRegistrar.path("planificada").path("valor").isNull()).isTrue();
        var posterior = consultar(linea, DESDE, HASTA, supervisor).path("produccion").get(0);
        assertThat(posterior.path("planificada").path("valor").asInt()).isEqualTo(100);
        assertThat(posterior.path("planificada").path("unidad").asText()).isEqualTo("kg");
        assertThat(posterior.path("planificada").path("cobertura").asText()).isEqualTo("COMPLETA");
        assertThat(posterior.path("real").path("valor").isNull()).isTrue();
        assertThat(posterior.path("real").path("cobertura").asText()).isEqualTo("SIN_DATOS");
    }

    @Test
    void guardaLaLineaDeLaMaquinaAlCrearUnaParadaSinLineaExplicita() throws Exception {
        UUID maquina = UUID.randomUUID(), causa = causa("Parada observada");
        jdbc.update("INSERT INTO maquinas (id, linea_id) VALUES (?, ?)", maquina, linea);
        var datos = json.createObjectNode().put("maquinaId", maquina.toString()).put("causaId", causa.toString())
                .put("inicio", "2025-04-01T10:05:00Z").put("descripcion", "Parada HU26");
        var creada = mvc.perform(post("/api/v1/paradas").with(user(login(supervisor))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(datos.toString()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.lineaId").value(linea.toString()))
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(creada).path("id").asText();
        mvc.perform(put("/api/v1/paradas/{id}", id).with(user(login(supervisor))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(datos.put("descripcion", "Descripción revisada").toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lineaId").value(linea.toString()));
        mvc.perform(post("/api/v1/paradas/{id}/reanudacion", id).with(user(login(supervisor))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"fin\":\"2025-04-01T11:00:00Z\"}"))
                .andExpect(status().isOk());

        var total = consultar(linea, DESDE, HASTA, supervisor).path("paradas").path("total");
        assertThat(total.path("valor").asInt()).isEqualTo(3300);
        assertThat(total.path("cobertura").asText()).isEqualTo("COMPLETA");
    }

    @Test
    void protegeElAreaDeUnaLineaConParadasAunqueNoTengaOrdenesNiAvances() throws Exception {
        UUID otraArea = area(), maquina = UUID.randomUUID();
        UUID responsable = cuenta(area, "RESPONSABLE_MANTENIMIENTO");
        jdbc.update("UPDATE usuarios SET areas_ids = ARRAY[cast(? AS uuid), cast(? AS uuid)] WHERE id = ?",
                area, otraArea, responsable);
        UUID auditorDestino = cuenta(otraArea, "AUDITORIA");
        jdbc.update("INSERT INTO maquinas (id, linea_id) VALUES (?, ?)", maquina, linea);
        parada(linea, maquina, causa("Causa del área original"), "2025-04-01T10:05:00Z", "2025-04-01T10:20:00Z");

        String traslado = """
                {"nombre":"Línea HU26","areaId":"%s","activo":true}
                """.formatted(otraArea);
        mvc.perform(put("/api/v1/lineas/{id}", linea).with(user(login(responsable))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(traslado))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("No se puede cambiar el área de una línea con paradas registradas."));
        mvc.perform(get(RUTA).with(user(login(auditorDestino))).param("lineaId", linea.toString())
                .param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isNotFound());
        assertThat(consultar(linea, DESDE, HASTA, supervisor).path("paradas").path("total").path("valor").asInt())
                .isEqualTo(900);

        UUID legada = linea(area);
        UUID maquinaLegada = UUID.randomUUID();
        jdbc.update("INSERT INTO maquinas (id, linea_id) VALUES (?, ?)", maquinaLegada, legada);
        parada(null, maquinaLegada, null, "2025-04-01T10:05:00Z", "2025-04-01T10:20:00Z");
        mvc.perform(put("/api/v1/lineas/{id}", legada).with(user(login(responsable))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(traslado)).andExpect(status().isConflict());
        mvc.perform(put("/api/v1/lineas/{id}", linea(area)).with(user(login(responsable))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(traslado)).andExpect(status().isOk());
    }

    @Test
    void recortaParadasAcumulaSimultaneasYReconstruyeLaCausaAlCorte() throws Exception {
        UUID anterior = causa("Anterior"), nueva = causa("Confirmada"), abierta = causa("Abierta"), borde = causa("Cero");
        UUID primera = parada(linea, null, nueva, "2025-04-01T09:50:00Z", "2025-04-01T10:20:00Z");
        cambiarCausa(primera, anterior, nueva, "2025-04-01T11:05:00Z");
        UUID segunda = parada(linea, null, nueva, "2025-04-01T10:10:00Z", "2025-04-01T10:20:00Z");
        cambiarCausa(segunda, anterior, nueva, "2025-04-01T10:15:00Z");
        parada(linea, null, nueva, "2025-04-01T10:55:00Z", "2025-04-01T11:10:00Z");
        parada(linea, null, abierta, "2025-04-01T10:50:00Z", null);
        parada(linea, null, borde, "2025-04-01T10:30:00Z", "2025-04-01T10:30:00Z");
        parada(linea, null, borde, "2025-04-01T09:50:00Z", DESDE);
        parada(linea, null, null, "2025-04-01T10:20:00Z", "2025-04-01T10:21:00Z");
        parada(linea, null, anterior, null, "2025-04-01T10:21:00Z");
        parada(linea, null, anterior, "2025-04-01T10:21:00Z", "2025-04-01T10:19:00Z");
        UUID maquina = UUID.randomUUID();
        jdbc.update("INSERT INTO maquinas (id, linea_id) VALUES (?, ?)", maquina, linea);
        parada(null, maquina, anterior, "2025-04-01T10:00:00Z", "2025-04-01T10:30:00Z");

        var resultados = consultar(linea, DESDE, HASTA, supervisor).path("paradas");
        var grupos = resultados.path("porCausa");
        var clasificada = porId(grupos, "causaId", anterior);
        assertThat(clasificada.path("duracion").path("valor").asInt()).isEqualTo(1200);
        assertThat(clasificada.path("duracion").path("motivos").toString())
                .contains("INTERVALO_PARADA_INVALIDO", "ATRIBUCION_LINEA_NO_VERIFICADA");
        assertThat(porId(grupos, "causaId", nueva).path("duracion").path("valor").asInt()).isEqualTo(900);
        assertThat(porId(grupos, "causaId", abierta).path("duracion").path("motivos").toString()).contains("PARADA_ABIERTA");
        var cero = porId(grupos, "causaId", borde);
        assertThat(cero.path("duracion").path("valor").asInt()).isZero();
        assertThat(cero.path("conteos").path("registros").asInt()).isEqualTo(1);
        assertThat(porId(grupos, "causaId", null).path("causa").asText()).isEqualTo("SIN_CLASIFICAR");
        assertThat(resultados.path("total").path("valor").asInt()).isEqualTo(2760);
    }

    @Test
    void usaEventosParaCancelarYExponeElEstadoHistoricoIncierto() throws Exception {
        var producto = producto("ud");
        UUID cancelada = orden(area, linea, producto, 70, "CANCELADA");
        UUID sinFecha = orden(area, linea, producto, 50, "CANCELADA");
        for (UUID id : new UUID[]{cancelada, sinFecha}) {
            programar(id, linea, 4, 10, 15, "PROGRAMACION_CONFIRMADA");
            reporte(id, linea, 1, 25, true, "2025-04-01T10:20:00Z");
        }
        jdbc.update("""
                INSERT INTO eventos_orden (id, orden_id, tipo, estado_nuevo, ocurrido_en)
                VALUES (?, ?, 'CANCELAR', 'CANCELADA', cast(? AS timestamptz))
                """, UUID.randomUUID(), cancelada, "2025-04-01T10:40:00Z");
        var antes = consultar(linea, DESDE, "2025-04-01T10:40:00Z", supervisor).path("produccion").get(0);
        assertThat(antes.path("planificada").path("valor").asInt()).isEqualTo(70);
        assertThat(antes.path("real").path("valor").asInt()).isEqualTo(25);
        assertThat(antes.path("real").path("motivos").toString()).contains("CANCELACION_HISTORICA_NO_VERIFICADA");
        var despues = consultar(linea, DESDE, HASTA, supervisor).path("produccion").get(0);
        assertThat(despues.path("real").path("valor").isNull()).isTrue();
        assertThat(despues.path("conteos").path("ordenes").asInt()).isEqualTo(1);
    }

    @Test
    void aplicaRolesAreaYPeriodoObservado() throws Exception {
        UUID otraArea = area(), ajena = linea(otraArea);
        UUID auditor = cuenta(area, "AUDITORIA");
        UUID soloOperacion = cuenta(area, "OPERACION");
        var producto = producto("ud");
        UUID ordenLocal = orden(area, linea, producto, 100, "FINALIZADA");
        programar(ordenLocal, linea, 4, 10, 18, "PROGRAMACION_CONFIRMADA");
        reporte(ordenLocal, linea, 1, 10, true, "2025-04-01T10:20:00Z");
        UUID ordenAjena = orden(otraArea, ajena, producto, 200, "FINALIZADA");
        programar(ordenAjena, linea, 4, 10, 18, "PROGRAMACION_CONFIRMADA");
        reporte(ordenAjena, ajena, 1, 20, true, "2025-04-01T10:20:00Z");
        UUID maquina = UUID.randomUUID();
        jdbc.update("INSERT INTO maquinas (id, linea_id) VALUES (?, ?)", maquina, ajena);
        UUID paradaAjena = parada(linea, maquina, null, "2025-04-01T10:10:00Z", "2025-04-01T10:25:00Z");
        jdbc.update("UPDATE paradas SET orden_id = ? WHERE id = ?", ordenAjena, paradaAjena);
        UUID paradaSinLinea = parada(null, maquina, null, "2025-04-01T10:10:00Z", "2025-04-01T10:25:00Z");
        jdbc.update("UPDATE paradas SET orden_id = ? WHERE id = ?", ordenLocal, paradaSinLinea);

        var datos = consultar(linea, DESDE, HASTA, auditor);
        assertThat(datos.path("produccion").get(0).path("real").path("valor").asInt()).isEqualTo(10);
        assertThat(datos.path("produccion").get(0).path("conteos").path("ordenes").asInt()).isEqualTo(1);
        assertThat(datos.path("paradas").path("conteos").path("registros").asInt()).isZero();
        mvc.perform(get(RUTA).with(user(login(auditor))).param("lineaId", ajena.toString())
                .param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isNotFound());
        mvc.perform(get(RUTA).with(user(login(soloOperacion))).param("lineaId", linea.toString())
                .param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isForbidden());
        mvc.perform(get(RUTA).with(user(login(supervisor))).param("lineaId", linea.toString())
                .param("desde", HASTA).param("hasta", DESDE)).andExpect(status().isBadRequest());

        Instant ahora = Instant.now();
        var enCurso = consultar(linea, DESDE, ahora.plusSeconds(3600).toString(), supervisor);
        assertThat(Instant.parse(enCurso.path("corte").asText())).isBetween(ahora, Instant.now());
        var futuro = consultar(linea, ahora.plusSeconds(3600).toString(), ahora.plusSeconds(7200).toString(), supervisor);
        assertThat(futuro.path("produccion").get(0).path("planificada").path("motivos").toString())
                .contains("PERIODO_SIN_OBSERVACION");
        assertThat(futuro.path("paradas").path("total").path("valor").isNull()).isTrue();
        assertThat(datos.path("zonaHoraria").asText()).isEqualTo("America/La_Paz");
    }

    private JsonNode consultar(UUID id, String desde, String hasta, UUID usuario) throws Exception {
        return json.readTree(mvc.perform(get(RUTA).with(user(login(usuario))).param("lineaId", id.toString())
                .param("desde", desde).param("hasta", hasta)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }

    private static JsonNode porId(JsonNode resultados, String campo, UUID id) {
        return StreamSupport.stream(resultados.spliterator(), false)
                .filter(r -> id == null ? r.path(campo).isNull() : id.toString().equals(r.path(campo).asText()))
                .findFirst().orElseThrow();
    }

    private UUID area() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO areas (id, nombre, activo) VALUES (?, 'Área HU26', true)", id);
        return id;
    }

    private UUID linea(UUID areaId) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO lineas (id, area_id, nombre, activo) VALUES (?, ?, 'Línea HU26', true)", id, areaId);
        return id;
    }

    private UUID cuenta(UUID areaId, String rol) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO usuarios (id, referencia_autenticacion, areas_ids, activo)
                VALUES (?, ?, ARRAY[cast(? AS uuid)], true)
                """, id, login(id), areaId);
        jdbc.update("""
                INSERT INTO usuario_roles (id, usuario_id, rol_id, asignado_en)
                SELECT ?, ?, id, CURRENT_TIMESTAMP - interval '1 day' FROM roles WHERE codigo = ?
                """, UUID.randomUUID(), id, rol);
        return id;
    }

    private static String login(UUID id) {
        return "indicadores-" + id;
    }

    private Producto producto(String unidad) {
        UUID id = UUID.randomUUID(), version = UUID.randomUUID();
        jdbc.update("INSERT INTO productos (id, nombre, unidad) VALUES (?, 'Producto HU26', ?)", id, unidad);
        jdbc.update("INSERT INTO versiones_producto (id, producto_id) VALUES (?, ?)", version, id);
        return new Producto(id, version);
    }

    private UUID orden(UUID areaId, UUID lineaId, Producto producto, int objetivo, String estado) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ordenes_produccion (id, area_id, linea_id, version_id, cantidad_objetivo, estado)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, areaId, lineaId, producto.version(), objetivo, estado);
        return id;
    }

    private void programar(UUID orden, UUID lineaId, int minutoEvento, int horaFin, int minutoFin, String tipo) {
        String horaEvento = minutoEvento < 10 ? "09" : "10";
        String marca = "2025-04-01T%s:%02d:00Z".formatted(horaEvento, minutoEvento);
        String fin = "2025-04-01T%02d:%02d:00Z".formatted(horaFin, minutoFin);
        var detalle = json.createObjectNode();
        detalle.putObject("nuevo").put("lineaId", lineaId.toString()).put("turnoId", turno.toString())
                .put("inicioProgramado", "2025-04-01T10:00:00Z").put("finProgramado", fin);
        jdbc.update("""
                INSERT INTO eventos_orden (id, orden_id, tipo, detalle, ocurrido_en)
                VALUES (?, ?, ?, cast(? AS jsonb), cast(? AS timestamptz))
                """, UUID.randomUUID(), orden, tipo, detalle.toString(), marca);
    }

    private UUID reporte(UUID orden, UUID lineaId, int revision, int aceptadas, boolean finale, String fecha) {
        UUID operacion = UUID.randomUUID(), id = UUID.randomUUID();
        jdbc.update("INSERT INTO operaciones_orden (id, orden_id) VALUES (?, ?)", operacion, orden);
        jdbc.update("""
                INSERT INTO reportes_avance_orden (id, orden_id, operacion_orden_id, linea_id, turno_id,
                    revision, clave_operacion, procesadas, aceptadas, rechazadas, pendientes, resultado_final,
                    descripcion, responsable_id, registrado_en)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?, 'Reporte HU26', ?, cast(? AS timestamptz))
                """, id, orden, operacion, lineaId, turno, revision, UUID.randomUUID(), aceptadas, aceptadas,
                finale, supervisor, fecha);
        return id;
    }

    private void correccion(UUID reporte, int aceptadas, String fecha) {
        jdbc.update("""
                INSERT INTO correcciones_produccion (id, reporte_id, revision, clave_operacion,
                    valores_anteriores, valores_nuevos, motivo, responsable_id, corregido_en)
                VALUES (?, ?, 1, ?, '{}', jsonb_build_object('aceptadas', cast(? AS integer)), 'Corrección HU26',
                    ?, cast(? AS timestamptz))
                """, UUID.randomUUID(), reporte, UUID.randomUUID(), aceptadas, supervisor, fecha);
    }

    private UUID causa(String nombre) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO causas_parada (id, nombre) VALUES (?, ?)", id, nombre);
        return id;
    }

    private UUID parada(UUID lineaId, UUID maquina, UUID causa, String inicio, String fin) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO paradas (id, linea_id, maquina_id, causa_id, inicio, fin)
                VALUES (?, ?, ?, ?, cast(? AS timestamptz), cast(? AS timestamptz))
                """, id, lineaId, maquina, causa, inicio, fin);
        return id;
    }

    private void cambiarCausa(UUID parada, UUID anterior, UUID nueva, String fecha) {
        jdbc.update("""
                INSERT INTO historial_causas_parada (id, parada_id, causa_anterior_id, causa_nueva_id, cambiado_en)
                VALUES (?, ?, ?, ?, cast(? AS timestamptz))
                """, UUID.randomUUID(), parada, anterior, nueva, fecha);
    }

    private record Producto(UUID id, UUID version) {
    }
}
