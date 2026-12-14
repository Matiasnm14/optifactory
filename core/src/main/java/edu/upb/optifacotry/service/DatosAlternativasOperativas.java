package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Material;
import edu.upb.optifacotry.repository.repos.MaterialRequeridoRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

@Component
class DatosAlternativasOperativas {
    private final JdbcClient jdbc;
    private final MaterialRequeridoRepository materiales;

    DatosAlternativasOperativas(JdbcClient jdbc, MaterialRequeridoRepository materiales) {
        this.jdbc = jdbc;
        this.materiales = materiales;
    }

    BigDecimal periodoCapacidad(UUID lineaId) {
        return jdbc.sql("""
                select extract(epoch from periodo_capacidad)
                from lineas where id = :id
                  and extract(year from periodo_capacidad) = 0
                  and extract(month from periodo_capacidad) = 0
                """).param("id", lineaId).query(BigDecimal.class).optional().orElse(null);
    }

    List<Recurso> candidatos(UUID versionId, UUID lineaId) {
        return jdbc.sql("""
                select op.id as operacion, m.id as maquina,
                       r.id is not null and r.maquina_id is null as cobertura_linea
                from operaciones_producto op
                left join recursos_compatibles r on r.operacion_id = op.id
                  and ((r.maquina_id is null and r.linea_id = :linea) or
                       ((r.linea_id is null or r.linea_id = :linea) and exists (
                         select 1 from maquinas rm
                         where rm.id = r.maquina_id and rm.linea_id = :linea and rm.activo)))
                left join maquinas m on m.id = r.maquina_id
                where op.version_id = :version
                order by op.id, m.id nulls last
                """).param("linea", lineaId).param("version", versionId)
                .query((rs, row) -> new Recurso(rs.getObject("operacion", UUID.class),
                        rs.getObject("maquina", UUID.class), rs.getBoolean("cobertura_linea"))).list();
    }

    List<UUID> maquinasConParada(UUID lineaId, UUID paradaAsumida, Instant inicio, Instant fin) {
        return jdbc.sql("""
                select distinct p.maquina_id from paradas p join maquinas m on m.id = p.maquina_id
                where m.linea_id = :linea and p.id is distinct from cast(:excluida as uuid)
                  and (p.inicio is null or p.inicio < :fin) and (p.fin is null or p.fin > :inicio)
                """).param("linea", lineaId).param("excluida", paradaAsumida)
                .param("inicio", Timestamp.from(inicio)).param("fin", Timestamp.from(fin))
                .query(UUID.class).list();
    }

    ProgramacionLinea programacionLinea(UUID lineaId, UUID ordenId, Instant inicio, Instant fin) {
        return jdbc.sql("""
                select coalesce(bool_or(inicio_programado < :fin and fin_programado > :inicio
                                        and fin_programado > inicio_programado), false) as solape,
                       coalesce(bool_or(inicio_programado is null or fin_programado is null
                                        or fin_programado <= inicio_programado), false) as sin_horario_verificable
                from ordenes_produccion
                where linea_id = :linea and id <> :orden and estado in ('PROGRAMADA','EN_PRODUCCION','PAUSADA')
                """).param("linea", lineaId).param("orden", ordenId)
                .param("inicio", Timestamp.from(inicio)).param("fin", Timestamp.from(fin))
                .query((rs, fila) -> new ProgramacionLinea(rs.getBoolean("solape"),
                        rs.getBoolean("sin_horario_verificable"))).single();
    }

    boolean suspendida(UUID areaId, UUID lineaId, UUID ordenId, Instant inicio, Instant fin) {
        return jdbc.sql("""
                select exists (select 1 from suspensiones_actividad s
                left join operaciones_orden op on op.id = s.operacion_orden_id
                -- La línea registrada en una suspensión de operación corresponde al alcance original.
                where ((op.orden_id = :orden) or
                       (s.operacion_orden_id is null and
                        (s.linea_id = :linea or (s.linea_id is null and s.area_id = :area))))
                  and (s.inicio is null or s.inicio < :fin)
                  and (s.reanudado_en is null or s.reanudado_por is null or s.reanudado_en > :inicio))
                """).param("area", areaId).param("linea", lineaId).param("orden", ordenId)
                .param("inicio", Timestamp.from(inicio)).param("fin", Timestamp.from(fin))
                .query(Boolean.class).single();
    }

    List<UUID> controlesObligatorios(UUID versionId) {
        return jdbc.sql("""
                select c.id from controles_calidad c
                left join operaciones_producto op on op.id = c.operacion_id
                where c.obligatorio = true and (c.version_id = :version or op.version_id = :version)
                order by c.id
                """).param("version", versionId).query(UUID.class).list();
    }

    List<Material> requerimientos(UUID versionId, BigDecimal pendiente) {
        if (versionId == null || pendiente == null) return List.of();
        var total = new TreeMap<UUID, Material>();
        for (var requisito : materiales.findByOperacion_Version_IdOrderByIdAsc(versionId)) {
            var articulo = requisito.getArticulo();
            var cantidad = requisito.getCantidadPorUnidad();
            if (articulo == null || articulo.getUnidad() == null || articulo.getUnidad().isBlank()
                    || cantidad == null || cantidad.signum() <= 0) continue;
            var material = new Material(articulo.getId(), articulo.getNombre(), articulo.getUnidad(),
                    cantidad.multiply(pendiente));
            total.merge(articulo.getId(), material, (a, b) ->
                    new Material(a.articuloId(), a.nombre(), a.unidad(), a.cantidadRequerida().add(b.cantidadRequerida())));
        }
        return List.copyOf(total.values());
    }

    record ProgramacionLinea(boolean solape, boolean sinHorarioVerificable) {
    }

    record Recurso(UUID operacion, UUID maquina, boolean coberturaLinea) {
        boolean compatible() {
            return maquina != null || coberturaLinea;
        }
    }
}
