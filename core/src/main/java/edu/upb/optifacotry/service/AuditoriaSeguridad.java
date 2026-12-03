package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.AuditoriaCambio;
import edu.upb.optifacotry.repository.entity.SuspensionActividad;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AuditoriaCambioRepository;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.time.Instant;
import java.util.UUID;

@Component
class AuditoriaSeguridad {

    static final String ACCIONES = "acciones_seguridad";
    static final String SUSPENSIONES = "suspensiones_actividad";
    static final String ASIGNAR_ACCION = "ASIGNAR_ACCION";
    static final String SUSPENDER = "SUSPENDER";
    static final String REANUDAR = "REANUDAR";
    static final String ESTADO_REPORTE = "estadoReporte";

    private final AuditoriaCambioRepository auditoria;

    AuditoriaSeguridad(AuditoriaCambioRepository auditoria) {
        this.auditoria = auditoria;
    }

    void registrarAsignacion(UUID accionId, Usuario actor, Instant fecha) {
        registrar(ACCIONES, accionId, ASIGNAR_ACCION, actor, fecha, null, null);
    }

    void registrarSuspension(SuspensionActividad suspension, String accion, Usuario actor, Instant fecha,
                              String estadoAnterior) {
        var anterior = JsonNodeFactory.instance.objectNode().put(ESTADO_REPORTE, estadoAnterior);
        var nuevo = JsonNodeFactory.instance.objectNode().put(ESTADO_REPORTE, suspension.getReporte().getEstado());
        registrar(SUSPENSIONES, suspension.getId(), accion, actor, fecha, anterior, nuevo);
    }

    private void registrar(String entidad, UUID id, String accion, Usuario actor, Instant fecha,
                           JsonNode anterior, JsonNode nuevo) {
        var evento = new AuditoriaCambio();
        evento.setEntidad(entidad);
        evento.setRegistroId(id);
        evento.setAccion(accion);
        evento.setUsuario(actor);
        evento.setOcurridoEn(fecha);
        evento.setValoresAnteriores(anterior);
        evento.setValoresNuevos(nuevo);
        auditoria.save(evento);
    }
}
